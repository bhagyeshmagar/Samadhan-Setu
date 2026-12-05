"""
notifications.py – In-app notification centre.

Endpoints
---------
GET  /api/notifications            – paginated unread + read list (newest first)
GET  /api/notifications/count      – unread count (lightweight, used for bell badge)
POST /api/notifications/{id}/read  – mark a single notification as read
POST /api/notifications/read-all   – mark every notification of this user as read
"""
from __future__ import annotations

import uuid
from datetime import datetime, timezone
from typing import Any, Dict, List, Optional

from fastapi import APIRouter, Depends, Header, HTTPException, Query, status
from fastapi.responses import JSONResponse
from pydantic import BaseModel
from sqlalchemy import select, update, func
from sqlalchemy.ext.asyncio import AsyncSession

from app.db.session import get_async_session as get_db
from app.auth import get_current_user, require_admin
from app.models.orm.user import User
from app.models.orm.complaint import Complaint
from app.models.orm.audit import Notification, NotificationPreference, NotificationDeliveryLog
from app.services.notification_service import (
    NOTIFICATION_EVENTS,
    VALID_NOTIFICATION_EVENT_KEYS,
    build_channel_payload,
    build_whatsapp_fallback_url,
    dispatch_gmail_api_message,
    dispatch_whatsapp_notification,
    get_notification_capabilities,
    infer_event_type_from_title,
    is_valid_email,
    normalize_whatsapp_phone,
)

router = APIRouter(prefix="/api/notifications", tags=["Notifications"])


# ── helpers ─────────────────────────────────────────────────────────────────

def _serialize(n: Notification) -> dict:
    return {
        "id": str(n.id),
        "complaint_id": str(n.complaint_id) if n.complaint_id else None,
        "type": n.type.value if hasattr(n.type, "value") else str(n.type),
        "title": n.title,
        "body": n.body,
        "is_read": n.is_read,
        "read_at": n.read_at.isoformat() if n.read_at else None,
        "created_at": n.created_at.isoformat(),
    }


def _default_events_map() -> Dict[str, Dict[str, bool]]:
    return {key: {"gmail": True, "whatsapp": True} for key in VALID_NOTIFICATION_EVENT_KEYS}


def _normalize_events_map(raw: Optional[Dict[str, Any]], base: Optional[Dict[str, Dict[str, bool]]] = None) -> Dict[str, Dict[str, bool]]:
    merged = {
        key: {
            "gmail": bool((base or {}).get(key, {}).get("gmail", True)),
            "whatsapp": bool((base or {}).get(key, {}).get("whatsapp", True)),
        }
        for key in VALID_NOTIFICATION_EVENT_KEYS
    }
    if isinstance(raw, dict):
        for key in VALID_NOTIFICATION_EVENT_KEYS:
            val = raw.get(key)
            if isinstance(val, dict):
                if "gmail" in val:
                    merged[key]["gmail"] = bool(val["gmail"])
                if "whatsapp" in val:
                    merged[key]["whatsapp"] = bool(val["whatsapp"])
    return merged


def _serialize_preferences(pref: NotificationPreference) -> dict:
    return {
        "gmail_enabled": bool(pref.gmail_enabled),
        "gmail_address": pref.gmail_address or "",
        "whatsapp_enabled": bool(pref.whatsapp_enabled),
        "whatsapp_phone": pref.whatsapp_phone or "",
        "events": _normalize_events_map(pref.events),
        "updated_at": pref.updated_at.isoformat() if pref.updated_at else datetime.now(timezone.utc).isoformat(),
    }


def _serialize_delivery_log(log: NotificationDeliveryLog) -> dict:
    return {
        "id": str(log.id),
        "notification_id": str(log.notification_id) if log.notification_id else None,
        "user_id": str(log.user_id),
        "recipient_name": log.recipient_name or "",
        "complaint_id": str(log.complaint_id) if log.complaint_id else None,
        "complaint_number": log.complaint_number,
        "event_type": log.event_type,
        "channel": log.channel,
        "recipient": log.recipient,
        "subject": log.subject,
        "message_preview": log.message_preview,
        "text_body": log.text_body,
        "html_body": log.html_body,
        "status": log.status,
        "mode": log.mode,
        "provider_message_id": log.provider_message_id,
        "fallback_url": log.fallback_url,
        "error_message": log.error_message,
        "created_at": log.created_at.isoformat() if log.created_at else datetime.now(timezone.utc).isoformat(),
        "dispatched_at": log.dispatched_at.isoformat() if log.dispatched_at else None,
    }


async def _get_or_create_preferences(db: AsyncSession, user: User) -> NotificationPreference:
    res = await db.execute(
        select(NotificationPreference).where(NotificationPreference.user_id == user.id)
    )
    pref = res.scalar_one_or_none()
    if pref:
        return pref

    pref = NotificationPreference(
        id=uuid.uuid4(),
        user_id=user.id,
        gmail_enabled=True,
        gmail_address=(user.email or "").strip() or None,
        whatsapp_enabled=True,
        whatsapp_phone=normalize_whatsapp_phone(user.phone) or None,
        events=_default_events_map(),
    )
    db.add(pref)
    await db.commit()
    await db.refresh(pref)
    return pref


def _parse_uuid_or_none(raw: Optional[str]) -> Optional[uuid.UUID]:
    if not raw:
        return None
    try:
        return uuid.UUID(str(raw).strip())
    except ValueError:
        return None


# ── schemas ─────────────────────────────────────────────────────────────────

class NotificationPreferencesUpdate(BaseModel):
    gmail_enabled: Optional[bool] = None
    gmail_address: Optional[str] = None
    whatsapp_enabled: Optional[bool] = None
    whatsapp_phone: Optional[str] = None
    events: Optional[Dict[str, Dict[str, bool]]] = None


class GmailDispatchPayload(BaseModel):
    log_ids: Optional[List[str]] = None
    log_id: Optional[str] = None
    notification_id: Optional[str] = None
    to_email: Optional[str] = None


class WhatsAppDispatchPayload(BaseModel):
    log_id: Optional[str] = None
    notification_id: Optional[str] = None
    to_phone: Optional[str] = None


class TestChannelPayload(BaseModel):
    channel: str
    to_email: Optional[str] = None
    to_phone: Optional[str] = None


# ── admin channel settings & delivery logs ───────────────────────────────────

@router.get("/preferences", summary="Get admin notification channel preferences")
async def get_notification_preferences(
    current_user: User = Depends(require_admin),
    db: AsyncSession = Depends(get_db),
):
    pref = await _get_or_create_preferences(db, current_user)
    return {
        "preferences": _serialize_preferences(pref),
        "events_catalog": NOTIFICATION_EVENTS,
        "capabilities": get_notification_capabilities(),
    }


@router.put("/preferences", summary="Update admin notification channel preferences")
async def update_notification_preferences(
    payload: NotificationPreferencesUpdate,
    current_user: User = Depends(require_admin),
    db: AsyncSession = Depends(get_db),
):
    pref = await _get_or_create_preferences(db, current_user)

    if payload.gmail_enabled is not None:
        pref.gmail_enabled = payload.gmail_enabled
    if payload.gmail_address is not None:
        clean_email = payload.gmail_address.strip()
        if clean_email and not is_valid_email(clean_email):
            raise HTTPException(status_code=400, detail="Enter a valid Gmail/email address.")
        pref.gmail_address = clean_email or None

    if payload.whatsapp_enabled is not None:
        pref.whatsapp_enabled = payload.whatsapp_enabled
    if payload.whatsapp_phone is not None:
        clean_phone = payload.whatsapp_phone.strip()
        if clean_phone:
            digits = normalize_whatsapp_phone(clean_phone)
            if not digits:
                raise HTTPException(
                    status_code=400,
                    detail="Enter a valid WhatsApp phone number with country code (10–15 digits).",
                )
            pref.whatsapp_phone = digits
        else:
            pref.whatsapp_phone = None

    if payload.events is not None:
        pref.events = _normalize_events_map(payload.events, pref.events)

    pref.updated_at = datetime.now(timezone.utc)
    db.add(pref)
    await db.commit()
    await db.refresh(pref)
    return {
        "ok": True,
        "preferences": _serialize_preferences(pref),
        "capabilities": get_notification_capabilities(),
    }


@router.get("/logs", summary="List notification channel delivery logs (Admin)")
async def list_notification_delivery_logs(
    channel: str = Query(default=""),
    status_filter: str = Query(default="", alias="status"),
    event_type: str = Query(default=""),
    scope: str = Query(default="mine"),
    q: str = Query(default=""),
    current_user: User = Depends(require_admin),
    db: AsyncSession = Depends(get_db),
):
    stmt = select(NotificationDeliveryLog).order_by(NotificationDeliveryLog.created_at.desc())
    if scope.strip().lower() != "all":
        stmt = stmt.where(NotificationDeliveryLog.user_id == current_user.id)

    scoped_logs = (await db.execute(stmt)).scalars().all()
    summary = {
        "total": len(scoped_logs),
        "sent": sum(1 for log in scoped_logs if log.status == "sent"),
        "queued": sum(1 for log in scoped_logs if log.status == "queued"),
        "fallback_ready": sum(1 for log in scoped_logs if log.status == "fallback_ready"),
        "failed": sum(1 for log in scoped_logs if log.status == "failed"),
        "gmail_queued": sum(1 for log in scoped_logs if log.channel == "gmail" and log.status == "queued"),
    }

    chan = channel.strip().lower()
    st = status_filter.strip().lower()
    evt = event_type.strip().lower()
    query_str = q.strip().lower()

    filtered = scoped_logs
    if chan in ("gmail", "whatsapp"):
        filtered = [log for log in filtered if log.channel == chan]
    if st in ("sent", "queued", "fallback_ready", "failed"):
        filtered = [log for log in filtered if log.status == st]
    if evt:
        filtered = [log for log in filtered if (log.event_type or "").lower() == evt]
    if query_str:
        filtered = [
            log
            for log in filtered
            if any(
                query_str in str(val).lower()
                for val in (log.complaint_number, log.recipient, log.recipient_name, log.subject, log.message_preview)
                if val
            )
        ]

    return {
        "items": [_serialize_delivery_log(log) for log in filtered[:200]],
        "summary": summary,
        "can_view_all": True,
        "capabilities": get_notification_capabilities(),
    }


@router.post("/dispatch/gmail", summary="Dispatch queued/existing alert via Gmail API (Admin)")
async def dispatch_gmail_notifications(
    payload: GmailDispatchPayload,
    x_gmail_access_token: Optional[str] = Header(default=None, alias="X-Gmail-Access-Token"),
    current_user: User = Depends(require_admin),
    db: AsyncSession = Depends(get_db),
):
    gmail_token = (x_gmail_access_token or "").strip()
    if not gmail_token:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Google account connection required. Please Sign in with Google first.",
        )

    target_logs: List[NotificationDeliveryLog] = []
    if payload.log_ids:
        log_uuids = [u for u in (_parse_uuid_or_none(lid) for lid in payload.log_ids[:20]) if u]
        if log_uuids:
            res = await db.execute(
                select(NotificationDeliveryLog).where(
                    NotificationDeliveryLog.id.in_(log_uuids),
                    NotificationDeliveryLog.channel == "gmail",
                )
            )
            target_logs.extend(res.scalars().all())
    elif payload.log_id:
        lid = _parse_uuid_or_none(payload.log_id)
        if lid:
            found = (
                await db.execute(
                    select(NotificationDeliveryLog).where(
                        NotificationDeliveryLog.id == lid,
                        NotificationDeliveryLog.channel == "gmail",
                    )
                )
            ).scalar_one_or_none()
            if found:
                target_logs.append(found)
    elif payload.notification_id:
        nid = _parse_uuid_or_none(payload.notification_id)
        notif = await db.get(Notification, nid) if nid else None
        if not notif:
            raise HTTPException(status_code=404, detail="Notification not found")

        existing = (
            await db.execute(
                select(NotificationDeliveryLog).where(
                    NotificationDeliveryLog.notification_id == notif.id,
                    NotificationDeliveryLog.channel == "gmail",
                )
            )
        ).scalar_one_or_none()
        prefs = await _get_or_create_preferences(db, current_user)
        recipient_email = (
            payload.to_email
            or (existing.recipient if existing else None)
            or prefs.gmail_address
            or current_user.email
            or ""
        ).strip()
        if not is_valid_email(recipient_email):
            raise HTTPException(status_code=400, detail="Valid recipient Gmail address is required.")

        if not existing:
            complaint = await db.get(Complaint, notif.complaint_id) if notif.complaint_id else None
            evt_type = infer_event_type_from_title(notif.title)
            formatted = build_channel_payload(
                event_type=evt_type,
                title=notif.title,
                body=notif.body,
                complaint_number=complaint.complaint_number if complaint else None,
                recipient_name=current_user.name,
            )
            existing = NotificationDeliveryLog(
                id=uuid.uuid4(),
                notification_id=notif.id,
                user_id=notif.user_id,
                recipient_name=current_user.name,
                complaint_id=notif.complaint_id,
                complaint_number=complaint.complaint_number if complaint else None,
                event_type=evt_type,
                channel="gmail",
                recipient=recipient_email,
                subject=formatted["subject"],
                message_preview=notif.body,
                text_body=formatted["text_body"],
                html_body=formatted["html_body"],
                status="queued",
                mode="gmail_api",
            )
            db.add(existing)
            await db.flush()
        else:
            existing.recipient = recipient_email
        target_logs.append(existing)

    if not target_logs:
        raise HTTPException(status_code=404, detail="No eligible Gmail notification found to dispatch.")

    results = []
    for log in target_logs:
        target_email = (
            payload.to_email.strip()
            if payload.to_email and len(target_logs) == 1
            else (log.recipient or "").strip()
        )
        if not is_valid_email(target_email):
            log.status = "failed"
            log.error_message = "Invalid recipient email address."
            results.append({"log": _serialize_delivery_log(log), "ok": False, "error": log.error_message, "auth_expired": False})
            continue

        log.recipient = target_email
        send_res = await dispatch_gmail_api_message(
            access_token=gmail_token,
            to_email=target_email,
            subject=log.subject or "[Samadhan Setu] Grievance Update",
            text_body=log.text_body or log.message_preview or "",
            html_body=log.html_body,
        )
        log.status = send_res["status"]
        log.provider_message_id = send_res["provider_message_id"]
        log.error_message = send_res["error"]
        log.dispatched_at = datetime.now(timezone.utc) if send_res["ok"] else None
        results.append({
            "log": _serialize_delivery_log(log),
            "ok": send_res["ok"],
            "error": send_res["error"],
            "auth_expired": bool(send_res.get("auth_expired")),
        })

    await db.commit()
    sent_count = sum(1 for r in results if r["ok"])
    failed_count = len(results) - sent_count
    auth_expired = any(r["auth_expired"] for r in results)
    status_code = 401 if auth_expired else (502 if failed_count == len(results) else 200)
    detail_msg = (
        f"Dispatched {sent_count} email{'s' if sent_count != 1 else ''} via Gmail API."
        if failed_count == 0
        else next((r["error"] for r in results if r["error"]), "Some Gmail deliveries failed.")
    )
    return JSONResponse(
        status_code=status_code,
        content={
            "ok": failed_count == 0,
            "sent_count": sent_count,
            "failed_count": failed_count,
            "auth_expired": auth_expired,
            "results": results,
            "detail": detail_msg,
        },
    )


@router.post("/dispatch/whatsapp", summary="Dispatch alert via Meta WhatsApp Cloud API or fallback (Admin)")
async def dispatch_whatsapp_notifications(
    payload: WhatsAppDispatchPayload,
    current_user: User = Depends(require_admin),
    db: AsyncSession = Depends(get_db),
):
    log: Optional[NotificationDeliveryLog] = None
    notif: Optional[Notification] = None

    if payload.log_id:
        lid = _parse_uuid_or_none(payload.log_id)
        if lid:
            log = (
                await db.execute(
                    select(NotificationDeliveryLog).where(
                        NotificationDeliveryLog.id == lid,
                        NotificationDeliveryLog.channel == "whatsapp",
                    )
                )
            ).scalar_one_or_none()
    elif payload.notification_id:
        nid = _parse_uuid_or_none(payload.notification_id)
        notif = await db.get(Notification, nid) if nid else None
        if not notif:
            raise HTTPException(status_code=404, detail="Notification not found")
        log = (
            await db.execute(
                select(NotificationDeliveryLog).where(
                    NotificationDeliveryLog.notification_id == notif.id,
                    NotificationDeliveryLog.channel == "whatsapp",
                )
            )
        ).scalar_one_or_none()

    prefs = await _get_or_create_preferences(db, current_user)
    digits = normalize_whatsapp_phone(
        payload.to_phone
        or (log.recipient if log else None)
        or prefs.whatsapp_phone
        or current_user.phone
    )
    if not digits:
        raise HTTPException(
            status_code=400,
            detail="Enter a valid WhatsApp phone number with country code (10–15 digits).",
        )

    if not log and notif:
        complaint = await db.get(Complaint, notif.complaint_id) if notif.complaint_id else None
        evt_type = infer_event_type_from_title(notif.title)
        formatted = build_channel_payload(
            event_type=evt_type,
            title=notif.title,
            body=notif.body,
            complaint_number=complaint.complaint_number if complaint else None,
            recipient_name=current_user.name,
        )
        log = NotificationDeliveryLog(
            id=uuid.uuid4(),
            notification_id=notif.id,
            user_id=notif.user_id,
            recipient_name=current_user.name,
            complaint_id=notif.complaint_id,
            complaint_number=complaint.complaint_number if complaint else None,
            event_type=evt_type,
            channel="whatsapp",
            recipient=digits,
            subject=notif.title,
            message_preview=formatted["whatsapp_text"],
            text_body=formatted["whatsapp_text"],
            status="fallback_ready",
            fallback_url=build_whatsapp_fallback_url(digits, formatted["whatsapp_text"]),
        )
        db.add(log)
        await db.flush()

    if not log:
        raise HTTPException(status_code=404, detail="Notification or delivery log not found.")

    log.recipient = digits
    msg_body = log.text_body or log.message_preview or "Samadhan Setu Grievance Update"
    send_res = await dispatch_whatsapp_notification(digits, msg_body)

    log.status = send_res["status"]
    log.mode = send_res.get("mode")
    log.provider_message_id = send_res.get("provider_message_id")
    log.fallback_url = send_res.get("fallback_url")
    log.error_message = send_res.get("error")
    if send_res["status"] == "sent":
        log.dispatched_at = datetime.now(timezone.utc)

    await db.commit()
    await db.refresh(log)
    return {
        "ok": bool(send_res.get("ok")),
        "mode": send_res.get("mode"),
        "status": send_res["status"],
        "fallback_url": send_res.get("fallback_url"),
        "provider_message_id": send_res.get("provider_message_id"),
        "error": send_res.get("error"),
        "log": _serialize_delivery_log(log),
    }


@router.post("/test", summary="Send a test Gmail or WhatsApp alert (Admin)")
async def send_test_notification_channel(
    payload: TestChannelPayload,
    x_gmail_access_token: Optional[str] = Header(default=None, alias="X-Gmail-Access-Token"),
    current_user: User = Depends(require_admin),
    db: AsyncSession = Depends(get_db),
):
    channel = (payload.channel or "").strip().lower()
    prefs = await _get_or_create_preferences(db, current_user)
    formatted = build_channel_payload(
        event_type="complaint_lodged",
        title="Test Alert — Samadhan Setu Notifications Connected",
        body=(
            f"This is a verification alert confirming that "
            f"{'Gmail' if channel == 'gmail' else 'WhatsApp'} notifications are active for "
            f"{current_user.name} ({current_user.role.value.replace('_', ' ')})."
        ),
        complaint_number="TEST-VERIFY",
        recipient_name=current_user.name,
    )

    if channel == "gmail":
        gmail_token = (x_gmail_access_token or "").strip()
        if not gmail_token:
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Connect your Google account with Sign in with Google before sending a test Gmail.",
            )
        target_email = (payload.to_email or prefs.gmail_address or current_user.email or "").strip()
        if not is_valid_email(target_email):
            raise HTTPException(status_code=400, detail="Enter a valid Gmail recipient address.")

        send_res = await dispatch_gmail_api_message(
            access_token=gmail_token,
            to_email=target_email,
            subject=formatted["subject"],
            text_body=formatted["text_body"],
            html_body=formatted["html_body"],
        )
        now = datetime.now(timezone.utc)
        log = NotificationDeliveryLog(
            id=uuid.uuid4(),
            user_id=current_user.id,
            recipient_name=current_user.name,
            complaint_number="TEST-VERIFY",
            event_type="complaint_lodged",
            channel="gmail",
            recipient=target_email,
            subject=formatted["subject"],
            message_preview=formatted["text_body"],
            text_body=formatted["text_body"],
            html_body=formatted["html_body"],
            status=send_res["status"],
            mode="gmail_api",
            provider_message_id=send_res["provider_message_id"],
            error_message=send_res["error"],
            dispatched_at=now if send_res["ok"] else None,
        )
        db.add(log)
        await db.commit()
        await db.refresh(log)

        status_code = 401 if send_res.get("auth_expired") else (200 if send_res["ok"] else 502)
        return JSONResponse(
            status_code=status_code,
            content={
                "ok": send_res["ok"],
                "status": send_res["status"],
                "provider_message_id": send_res["provider_message_id"],
                "auth_expired": bool(send_res.get("auth_expired")),
                "detail": f"Test email sent to {target_email} via Gmail API." if send_res["ok"] else send_res["error"],
                "log": _serialize_delivery_log(log),
            },
        )

    if channel == "whatsapp":
        digits = normalize_whatsapp_phone(payload.to_phone or prefs.whatsapp_phone or current_user.phone)
        if not digits:
            raise HTTPException(
                status_code=400,
                detail="Enter a valid WhatsApp phone number with country code (10–15 digits).",
            )
        send_res = await dispatch_whatsapp_notification(digits, formatted["whatsapp_text"])
        now = datetime.now(timezone.utc)
        log = NotificationDeliveryLog(
            id=uuid.uuid4(),
            user_id=current_user.id,
            recipient_name=current_user.name,
            complaint_number="TEST-VERIFY",
            event_type="complaint_lodged",
            channel="whatsapp",
            recipient=digits,
            subject="Test Alert — WhatsApp Notification",
            message_preview=formatted["whatsapp_text"],
            text_body=formatted["whatsapp_text"],
            status=send_res["status"],
            mode=send_res.get("mode"),
            provider_message_id=send_res.get("provider_message_id"),
            fallback_url=send_res.get("fallback_url"),
            error_message=send_res.get("error"),
            dispatched_at=now if send_res["status"] == "sent" else None,
        )
        db.add(log)
        await db.commit()
        await db.refresh(log)

        detail_msg = (
            f"Test WhatsApp message delivered to +{digits} via Meta Cloud API."
            if send_res["status"] == "sent"
            else (
                "Meta WhatsApp Cloud API credentials are not configured yet. Use the instant WhatsApp link below to send."
                if send_res["status"] == "fallback_ready"
                else send_res.get("error")
            )
        )
        return {
            "ok": bool(send_res.get("ok")),
            "mode": send_res.get("mode"),
            "status": send_res["status"],
            "fallback_url": send_res.get("fallback_url"),
            "provider_message_id": send_res.get("provider_message_id"),
            "detail": detail_msg,
            "log": _serialize_delivery_log(log),
        }

    raise HTTPException(status_code=400, detail="Invalid test channel. Must be gmail or whatsapp.")


# ── routes ───────────────────────────────────────────────────────────────────

@router.get("", summary="List notifications for the current user")
async def list_notifications(
    page: int = Query(1, ge=1, description="Page number (1-based)"),
    per_page: int = Query(20, ge=1, le=100, description="Results per page"),
    unread_only: bool = Query(False, description="Return only unread notifications"),
    current_user: User = Depends(get_current_user),
    db: AsyncSession = Depends(get_db),
):
    """Return notifications for the authenticated user, newest first."""
    q = (
        select(Notification)
        .where(Notification.user_id == current_user.id)
        .order_by(Notification.created_at.desc())
    )
    if unread_only:
        q = q.where(Notification.is_read == False)  # noqa: E712

    # Count total (for pagination metadata)
    count_q = select(func.count()).select_from(q.subquery())
    total: int = (await db.execute(count_q)).scalar_one()

    # Apply pagination
    offset = (page - 1) * per_page
    rows = (await db.execute(q.offset(offset).limit(per_page))).scalars().all()

    return {
        "total":    total,
        "page":     page,
        "per_page": per_page,
        "pages":    max(1, (total + per_page - 1) // per_page),
        "items":    [_serialize(n) for n in rows],
    }


@router.get("/count", summary="Unread notification count")
async def get_unread_count(
    current_user: User = Depends(get_current_user),
    db: AsyncSession = Depends(get_db),
):
    """Lightweight endpoint used for the navbar bell badge."""
    q = (
        select(func.count())
        .select_from(Notification)
        .where(
            Notification.user_id == current_user.id,
            Notification.is_read == False,  # noqa: E712
        )
    )
    count: int = (await db.execute(q)).scalar_one()
    return {"unread_count": count}


@router.post("/{notification_id}/read", summary="Mark a notification as read")
async def mark_read(
    notification_id: uuid.UUID,
    current_user: User = Depends(get_current_user),
    db: AsyncSession = Depends(get_db),
):
    """Mark a single notification as read. Returns 404 if not found or not owned by user."""
    result = await db.execute(
        select(Notification).where(
            Notification.id == notification_id,
            Notification.user_id == current_user.id,
        )
    )
    notif = result.scalar_one_or_none()
    if not notif:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Notification not found")

    if not notif.is_read:
        notif.is_read = True
        notif.read_at = datetime.now(timezone.utc)
        db.add(notif)
        await db.commit()
        await db.refresh(notif)

    return {"ok": True, "notification": _serialize(notif)}


@router.post("/read-all", summary="Mark all notifications as read")
async def mark_all_read(
    current_user: User = Depends(get_current_user),
    db: AsyncSession = Depends(get_db),
):
    """Bulk-mark all unread notifications as read for the current user."""
    now = datetime.now(timezone.utc)
    result = await db.execute(
        update(Notification)
        .where(
            Notification.user_id == current_user.id,
            Notification.is_read == False,  # noqa: E712
        )
        .values(is_read=True, read_at=now)
    )
    await db.commit()
    updated = result.rowcount
    return {"ok": True, "marked_read": updated}
