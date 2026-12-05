"""
Multi-Role Departmental Governance Workflow Router (PostgreSQL / FastAPI)
Implements the 8-step grievance redressal lifecycle with strict task isolation:
  - Nodal Officer (/api/workflow/nodal/*)
  - Inspection Officer (/api/workflow/inspector/*) — strictly isolated to assigned complaints
  - Field Team Lead (/api/workflow/team/*) — strictly isolated to own team's complaints
"""
from __future__ import annotations

import math
import os
import re
import uuid
from datetime import datetime, timedelta, timezone
from typing import Optional

from fastapi import APIRouter, Body, Depends, File, Form, HTTPException, Query, UploadFile, status
from pydantic import BaseModel, Field
from sqlalchemy import or_, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.auth import (
    require_inspection_officer,
    require_nodal_officer,
    require_team_lead,
)
from app.db.session import get_async_session
from app.models.orm import (
    AuditLog,
    Complaint,
    ComplaintMedia,
    ComplaintPriority,
    ComplaintStatus,
    ComplaintTimeline,
    Department,
    MediaType,
    Officer,
    Team,
    User,
)
from app.models.orm.enums import UserRole
from app.services.state_machine import is_valid_transition
from app.services.storage import storage

router = APIRouter(prefix="/api/workflow", tags=["Multi-Role Workflow"])

MAX_PROOF_BYTES = 5 * 1024 * 1024
MAX_PROOF_FILES = 4
ALLOWED_IMAGE_TYPES = {"image/jpeg", "image/jpg", "image/png", "image/webp"}
ALLOWED_GPS_SOURCES = {"live_gps", "exif_gps", "manual_pin", "manual_fallback"}

MEDIA_TYPE_TO_STAGE = {
    MediaType.PROOF_PHOTO: ("citizen_proof", "citizen"),
    MediaType.INSPECTION_PHOTO: ("initial_inspection", "inspection"),
    MediaType.RESOLUTION_PHOTO: ("team_resolution", "resolution"),
    MediaType.VERIFICATION_PHOTO: ("final_verification", "verification"),
}

_GPS_SOURCE_RE = re.compile(r"gps_source=([a-z0-9_]+)", re.IGNORECASE)
_GPS_ACCURACY_RE = re.compile(r"accuracy=([0-9]+(?:\.[0-9]+)?)m", re.IGNORECASE)


def _parse_device_metadata(device_info: Optional[str]) -> tuple[Optional[str], Optional[float]]:
    if not device_info:
        return None, None
    src_match = _GPS_SOURCE_RE.search(device_info)
    acc_match = _GPS_ACCURACY_RE.search(device_info)
    gps_source = src_match.group(1).lower() if src_match else None
    gps_accuracy_m = float(acc_match.group(1)) if acc_match else None
    return gps_source, gps_accuracy_m


def _detect_image_magic_type(raw: bytes) -> Optional[str]:
    if not raw or len(raw) < 12:
        return None
    if raw[:3] == b"\xff\xd8\xff":
        return "image/jpeg"
    if raw[:8] == b"\x89PNG\r\n\x1a\n":
        return "image/png"
    if raw[:4] == b"RIFF" and raw[8:12] == b"WEBP":
        return "image/webp"
    return None


def _validate_gps_metadata(
    latitude: Optional[float],
    longitude: Optional[float],
    gps_accuracy: Optional[float] = None,
    gps_source: Optional[str] = None,
    *,
    required: bool = True,
) -> tuple[Optional[float], Optional[float], Optional[float], str]:
    if latitude is None and longitude is None:
        if required:
            raise HTTPException(
                status_code=status.HTTP_400_BAD_REQUEST,
                detail="GPS latitude and longitude coordinates are required.",
            )
        return None, None, None, "manual_fallback"
    if latitude is None or longitude is None:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Both latitude and longitude must be provided together.",
        )
    if not (-90.0 <= latitude <= 90.0):
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Latitude must be between -90 and 90 degrees.",
        )
    if not (-180.0 <= longitude <= 180.0):
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Longitude must be between -180 and 180 degrees.",
        )

    clean_accuracy: Optional[float] = None
    if gps_accuracy is not None and 0.0 <= gps_accuracy <= 100000.0:
        clean_accuracy = round(gps_accuracy, 1)

    norm_source = (gps_source or "live_gps").strip().lower()
    if norm_source == "gps":
        norm_source = "live_gps"
    if norm_source not in ALLOWED_GPS_SOURCES:
        norm_source = "manual_fallback"

    return round(latitude, 6), round(longitude, 6), clean_accuracy, norm_source


def compute_distance_meters(
    lat1: Optional[float],
    lon1: Optional[float],
    lat2: Optional[float],
    lon2: Optional[float],
) -> Optional[int]:
    if lat1 is None or lon1 is None or lat2 is None or lon2 is None:
        return None
    r = 6371000.0
    p1 = math.radians(lat1)
    p2 = math.radians(lat2)
    dp = math.radians(lat2 - lat1)
    dl = math.radians(lon2 - lon1)
    a = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    c = 2 * math.atan2(math.sqrt(a), math.sqrt(max(0.0, 1 - a)))
    return int(round(r * c))


async def _get_officer_profile(session: AsyncSession, user: User) -> Officer:
    res = await session.execute(select(Officer).where(Officer.user_id == user.id))
    officer = res.scalars().first()
    if not officer or not officer.is_active:
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="Active departmental officer profile is required.",
        )
    return officer


async def _save_proof_upload(
    session: AsyncSession,
    complaint: Complaint,
    uploader: User,
    media_type: MediaType,
    file: UploadFile,
    latitude: Optional[float],
    longitude: Optional[float],
    device_info: str,
    captured_at: Optional[datetime] = None,
) -> ComplaintMedia:
    if not file:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="A valid image file (JPEG, PNG, or WEBP) is required as proof.",
        )
    if file.content_type and file.content_type.lower() not in ALLOWED_IMAGE_TYPES:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Only raster image files (JPEG, PNG, or WEBP) are permitted as proof.",
        )
    raw = await file.read()
    if not raw or len(raw) > MAX_PROOF_BYTES:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Proof photo must be non-empty and under 5 MB.",
        )
    detected_mime = _detect_image_magic_type(raw)
    if not detected_mime:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="File failed image integrity check. Upload a genuine JPEG, PNG, or WEBP photo.",
        )

    mime_to_ext = {"image/jpeg": ".jpg", "image/png": ".png", "image/webp": ".webp"}
    ext = mime_to_ext.get(detected_mime, ".jpg")

    safe_name = f"{media_type.value}_{complaint.id}_{uuid.uuid4().hex[:8]}{ext}"
    storage_key = f"proofs/{safe_name}"
    await storage.save_file(raw, key=storage_key)

    now_utc = datetime.now(timezone.utc)
    media = ComplaintMedia(
        id=uuid.uuid4(),
        complaint_id=complaint.id,
        media_type=media_type,
        s3_key=storage_key,
        file_name=os.path.basename(file.filename or safe_name)[:120],
        file_size_bytes=len(raw),
        mime_type=detected_mime,
        latitude=latitude,
        longitude=longitude,
        captured_at=captured_at or now_utc,
        device_info=device_info[:250],
        has_watermark=True,
        uploaded_by=uploader.id,
        created_at=now_utc,
    )
    session.add(media)
    return media


async def _collect_proof_files(
    files: Optional[list[UploadFile]],
    file: Optional[UploadFile],
) -> list[UploadFile]:
    collected: list[UploadFile] = []
    if files:
        collected.extend(f for f in files if f is not None)
    if file is not None:
        collected.append(file)
    if len(collected) > MAX_PROOF_FILES:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail=f"You can upload at most {MAX_PROOF_FILES} proof photos per submission.",
        )
    return collected


def _serialize_proof_record(
    m: ComplaintMedia,
    c: Complaint,
    uploader_name: Optional[str],
    stage_notes: dict[str, str],
) -> tuple[str, dict]:
    stage, group_key = MEDIA_TYPE_TO_STAGE.get(m.media_type, ("citizen_proof", "citizen"))
    dist = (
        0
        if stage == "citizen_proof"
        else compute_distance_meters(c.latitude, c.longitude, m.latitude, m.longitude)
    )
    gps_source, gps_accuracy_m = _parse_device_metadata(m.device_info)
    fallback_note = (
        c.description
        if stage == "citizen_proof"
        else (c.resolution_remarks if stage == "team_resolution" else stage_notes.get(stage))
    )
    note = stage_notes.get(stage) or fallback_note
    ts = m.captured_at or m.created_at
    lat = m.latitude if m.latitude is not None else (c.latitude if stage == "citizen_proof" else None)
    lng = m.longitude if m.longitude is not None else (c.longitude if stage == "citizen_proof" else None)
    return group_key, {
        "id": str(m.id),
        "stage": stage,
        "media_type": m.media_type.value,
        "file_name": m.file_name,
        "url": f"/api/media/{m.id}",
        "s3_key": m.s3_key,
        "latitude": lat,
        "longitude": lng,
        "gps_source": gps_source,
        "gps_accuracy_m": gps_accuracy_m,
        "distance_meters": dist,
        "distance_from_citizen_m": dist,
        "captured_at": ts.isoformat() if ts else None,
        "uploaded_by": str(m.uploaded_by) if m.uploaded_by else None,
        "uploaded_by_name": uploader_name or "Field Official",
        "notes": note,
    }


async def _serialize_complaints(session: AsyncSession, complaints: list[Complaint]) -> list[dict]:
    if not complaints:
        return []

    complaint_ids = [c.id for c in complaints]
    dept_ids = {c.department_id for c in complaints if c.department_id}
    officer_ids = {
        oid
        for c in complaints
        for oid in (c.nodal_officer_id, c.assigned_inspector_id, c.verification_inspector_id)
        if oid
    }
    team_ids = {c.assigned_team_id for c in complaints if c.assigned_team_id}
    user_ids = {c.citizen_id for c in complaints if c.citizen_id}

    media_res = await session.execute(
        select(ComplaintMedia)
        .where(ComplaintMedia.complaint_id.in_(complaint_ids))
        .order_by(ComplaintMedia.created_at.asc())
    )
    media_by_complaint: dict[uuid.UUID, list[ComplaintMedia]] = {}
    for m in media_res.scalars().all():
        media_by_complaint.setdefault(m.complaint_id, []).append(m)
        if m.uploaded_by:
            user_ids.add(m.uploaded_by)

    timeline_res = await session.execute(
        select(ComplaintTimeline)
        .where(ComplaintTimeline.complaint_id.in_(complaint_ids))
        .order_by(ComplaintTimeline.created_at.asc())
    )
    timeline_by_complaint: dict[uuid.UUID, list[ComplaintTimeline]] = {}
    for t in timeline_res.scalars().all():
        timeline_by_complaint.setdefault(t.complaint_id, []).append(t)
        if t.changed_by:
            user_ids.add(t.changed_by)

    depts_map: dict[uuid.UUID, Department] = {}
    if dept_ids:
        res = await session.execute(select(Department).where(Department.id.in_(dept_ids)))
        depts_map = {d.id: d for d in res.scalars().all()}

    officers_map: dict[uuid.UUID, Officer] = {}
    if officer_ids:
        res = await session.execute(select(Officer).where(Officer.id.in_(officer_ids)))
        for off in res.scalars().all():
            officers_map[off.id] = off
            if off.user_id:
                user_ids.add(off.user_id)

    teams_map: dict[uuid.UUID, Team] = {}
    team_lead_officer_by_team: dict[uuid.UUID, Officer] = {}
    if team_ids:
        res = await session.execute(select(Team).where(Team.id.in_(team_ids)))
        for tm in res.scalars().all():
            teams_map[tm.id] = tm
            if tm.head_officer_id:
                user_ids.add(tm.head_officer_id)
        lead_res = await session.execute(
            select(Officer).where(
                Officer.team_id.in_(team_ids),
                Officer.officer_role == "team_lead",
            )
        )
        for lead_off in lead_res.scalars().all():
            if lead_off.team_id and lead_off.team_id not in team_lead_officer_by_team:
                team_lead_officer_by_team[lead_off.team_id] = lead_off
                if lead_off.user_id:
                    user_ids.add(lead_off.user_id)

    users_map: dict[uuid.UUID, User] = {}
    if user_ids:
        res = await session.execute(select(User).where(User.id.in_(user_ids)))
        users_map = {u.id: u for u in res.scalars().all()}

    serialized: list[dict] = []
    for c in complaints:
        tl_rows = timeline_by_complaint.get(c.id, [])
        stage_notes: dict[str, str] = {}
        status_history: list[dict] = []
        for row in tl_rows:
            actor = users_map.get(row.changed_by) if row.changed_by else None
            if row.status_to == ComplaintStatus.INSPECTION_SUBMITTED.value and row.notes:
                stage_notes["initial_inspection"] = row.notes
            elif row.status_to in {
                ComplaintStatus.VERIFICATION_SUBMITTED.value,
                ComplaintStatus.REDRESSAL_REWORK.value,
            } and row.notes:
                stage_notes["final_verification"] = row.notes
            status_history.append(
                {
                    "id": str(row.id),
                    "from_status": row.status_from,
                    "to_status": row.status_to,
                    "actor_role": row.actor_role,
                    "remarks": row.notes or "",
                    "notes": row.notes or "",
                    "updated_by_name": actor.name if actor else None,
                    "created_at": row.created_at.isoformat() if row.created_at else None,
                }
            )

        grouped = {"citizen": [], "inspection": [], "resolution": [], "verification": []}
        proof_records: list[dict] = []
        for m in media_by_complaint.get(c.id, []):
            uploader = users_map.get(m.uploaded_by) if m.uploaded_by else None
            group_key, rec = _serialize_proof_record(
                m, c, uploader.name if uploader else None, stage_notes
            )
            grouped[group_key].append(rec)
            proof_records.append(rec)

        dept = depts_map.get(c.department_id) if c.department_id else None
        nodal_off = officers_map.get(c.nodal_officer_id) if c.nodal_officer_id else None
        insp_off = officers_map.get(c.assigned_inspector_id) if c.assigned_inspector_id else None
        verif_off = (
            officers_map.get(c.verification_inspector_id)
            if c.verification_inspector_id
            else insp_off
        )
        team_obj = teams_map.get(c.assigned_team_id) if c.assigned_team_id else None
        citizen_obj = users_map.get(c.citizen_id) if (c.citizen_id and not c.is_anonymous) else None

        nodal_user = users_map.get(nodal_off.user_id) if nodal_off else None
        insp_user = users_map.get(insp_off.user_id) if insp_off else None
        verif_user = users_map.get(verif_off.user_id) if verif_off else None

        team_lead_name = None
        if team_obj:
            if team_obj.head_officer_id and team_obj.head_officer_id in users_map:
                team_lead_name = users_map[team_obj.head_officer_id].name
            elif team_obj.id in team_lead_officer_by_team:
                lead_uid = team_lead_officer_by_team[team_obj.id].user_id
                if lead_uid in users_map:
                    team_lead_name = users_map[lead_uid].name

        serialized.append(
            {
                "id": str(c.id),
                "complaint_number": c.complaint_number,
                "title": c.title,
                "description": c.description,
                "category": c.category,
                "sub_category": c.sub_category,
                "priority": c.priority.value if c.priority else "medium",
                "ai_confidence": c.ai_confidence,
                "status": c.status.value if c.status else "submitted",
                "address": c.address,
                "ward": c.ward,
                "location": c.address or c.ward or "",
                "city": c.city,
                "state": c.state,
                "latitude": c.latitude,
                "longitude": c.longitude,
                "department_id": str(c.department_id) if c.department_id else None,
                "department_name": dept.name if dept else c.category,
                "nodal_officer_id": str(c.nodal_officer_id) if c.nodal_officer_id else None,
                "nodal_officer_name": nodal_user.name if nodal_user else None,
                "assigned_inspector_id": str(c.assigned_inspector_id) if c.assigned_inspector_id else None,
                "assigned_inspector_name": insp_user.name if insp_user else None,
                "assigned_inspector_employee_id": insp_off.employee_id if insp_off else None,
                "verification_inspector_id": str(c.verification_inspector_id) if c.verification_inspector_id else None,
                "verification_inspector_name": verif_user.name if verif_user else None,
                "assigned_team_id": str(c.assigned_team_id) if c.assigned_team_id else None,
                "assigned_team_name": team_obj.name if team_obj else None,
                "assigned_team_code": team_obj.code if team_obj else None,
                "assigned_team_lead_name": team_lead_name,
                "rework_reason": c.rework_reason,
                "resolution_remarks": c.resolution_remarks,
                "sla_deadline": c.sla_deadline.isoformat() if c.sla_deadline else None,
                "created_at": c.created_at.isoformat() if c.created_at else None,
                "updated_at": c.updated_at.isoformat() if c.updated_at else None,
                "resolved_at": c.resolved_at.isoformat() if c.resolved_at else None,
                "citizen": {
                    "id": str(citizen_obj.id),
                    "name": citizen_obj.name,
                    "full_name": citizen_obj.name,
                    "email": citizen_obj.email,
                    "phone": citizen_obj.phone,
                }
                if citizen_obj
                else None,
                "attachments": [p["url"] for p in grouped["citizen"]],
                "citizen_evidence": [p["url"] for p in grouped["citizen"]],
                "inspection_images": [p["url"] for p in grouped["inspection"]],
                "resolution_proof": [p["url"] for p in grouped["resolution"]],
                "verification_proof": [p["url"] for p in grouped["verification"]],
                "proof_records": proof_records,
                "proofs": grouped,
                "status_history": status_history,
            }
        )
    return serialized


async def _serialize_complaint(session: AsyncSession, c: Complaint) -> dict:
    await session.refresh(c)
    return (await _serialize_complaints(session, [c]))[0]


async def _build_upload_response(
    session: AsyncSession,
    complaint: Complaint,
    saved_media: list[ComplaintMedia],
) -> dict:
    """Serialize complaint after upload and include newly uploaded proof items."""
    detail = await _serialize_complaint(session, complaint)
    saved_ids = {str(m.id) for m in saved_media}
    uploaded_proofs = [p for p in detail["proof_records"] if p["id"] in saved_ids]
    return {**detail, "uploaded_proofs": uploaded_proofs}


def _record_transition(
    session: AsyncSession,
    complaint: Complaint,
    old_status: str,
    new_status: str,
    actor: User,
    notes: str,
    action: str,
    details: Optional[dict] = None,
) -> None:
    session.add(
        ComplaintTimeline(
            complaint_id=complaint.id,
            status_from=old_status,
            status_to=new_status,
            changed_by=actor.id,
            actor_role=actor.role.value,
            notes=notes,
        )
    )
    session.add(
        AuditLog(
            action=action,
            entity_type="complaint",
            entity_id=str(complaint.id),
            actor_id=actor.id,
            actor_role=actor.role.value,
            details=details or {"from": old_status, "to": new_status},
        )
    )
    if complaint.citizen_id and old_status != new_status:
        from app.models.orm.audit import Notification
        from app.models.orm.enums import NotificationType
        from app.services.notification_service import schedule_citizen_stage_email

        stage_label = (new_status or "updated").replace("_", " ").title()
        notif_type = (
            NotificationType.FEEDBACK_REQUEST
            if new_status == ComplaintStatus.RESOLVED.value
            else NotificationType.ASSIGNMENT
            if "assigned" in (new_status or "")
            else NotificationType.STATUS_CHANGE
        )
        notif_title = f"Grievance #{complaint.complaint_number} — {stage_label}"
        notif_body = f"Your grievance '{complaint.title}' moved to {stage_label}."
        if notes:
            notif_body += f" Note: {notes}"

        session.add(
            Notification(
                user_id=complaint.citizen_id,
                complaint_id=complaint.id,
                type=notif_type,
                title=notif_title,
                body=notif_body,
            )
        )
        schedule_citizen_stage_email(
            citizen_id=complaint.citizen_id,
            complaint_number=complaint.complaint_number,
            title=complaint.title,
            stage_status=new_status,
            notes=notes,
        )


PRIORITY_SLA_HOURS = {
    "critical": (24, 4.5),
    "high": (48, 3.5),
    "medium": (72, 2.5),
    "low": (168, 1.5),
}


def _apply_assignment_priority(complaint: Complaint, priority_value: Optional[str]) -> Optional[str]:
    if not priority_value:
        return None
    normalized = priority_value.strip().lower()
    if normalized not in PRIORITY_SLA_HOURS:
        raise HTTPException(
            status_code=400,
            detail="Invalid priority level. Must be one of: low, medium, high, critical.",
        )
    sla_hours, score = PRIORITY_SLA_HOURS[normalized]
    complaint.priority = ComplaintPriority(normalized)
    complaint.priority_score = score
    complaint.sla_deadline = datetime.now(timezone.utc) + timedelta(hours=sla_hours)
    return f" [Priority: {normalized.upper()} · {sla_hours}h SLA]"


# ─── Request Schemas ──────────────────────────────────────────────────────────

class AssignInspectorRequest(BaseModel):
    inspector_id: uuid.UUID
    notes: Optional[str] = None
    priority: Optional[str] = Field(default=None, pattern="^(low|medium|high|critical)$")


class ReviewInspectionRequest(BaseModel):
    decision: str = Field(..., pattern="^(approve|rework|reassign)$")
    reason: Optional[str] = None
    new_inspector_id: Optional[uuid.UUID] = None


class AssignTeamRequest(BaseModel):
    team_id: uuid.UUID
    notes: Optional[str] = None
    priority: Optional[str] = Field(default=None, pattern="^(low|medium|high|critical)$")


class FinalDecisionRequest(BaseModel):
    decision: str = Field(..., pattern="^(approve|rework_team|reassign_team|reverify)$")
    reason: Optional[str] = None
    new_team_id: Optional[uuid.UUID] = None
    new_inspector_id: Optional[uuid.UUID] = None


class StartWorkRequest(BaseModel):
    notes: Optional[str] = None


# ─── PURE DASHBOARD PROJECTION HELPERS ────────────────────────────────────────

def build_nodal_metrics(serialized_complaints: list[dict]) -> dict:
    return {
        "total": len(serialized_complaints),
        "new_intake": sum(
            1 for c in serialized_complaints if c["status"] in {"submitted", "verified", "assigned"}
        ),
        "inspection_in_flight": sum(
            1 for c in serialized_complaints if c["status"] in {"inspection_assigned", "inspection_rework"}
        ),
        "inspection_review": sum(
            1 for c in serialized_complaints if c["status"] == "inspection_submitted"
        ),
        "ready_for_team": sum(
            1 for c in serialized_complaints if c["status"] in {"inspection_verified", "redressal_rework"}
        ),
        "active_field_work": sum(
            1
            for c in serialized_complaints
            if c["status"] in {"team_assigned", "work_in_progress", "verification_assigned"}
        ),
        "final_approval": sum(
            1 for c in serialized_complaints if c["status"] == "verification_submitted"
        ),
        "resolved": sum(
            1 for c in serialized_complaints if c["status"] in {"resolved", "closed"}
        ),
    }


def build_inspector_dashboard_payload(
    inspector_id: str,
    officer_meta: dict,
    items: list[dict],
) -> dict:
    initial_inspections = [
        c
        for c in items
        if c.get("assigned_inspector_id") == inspector_id
        and c.get("status") in {"inspection_assigned", "inspection_rework"}
    ]
    post_verifications = [
        c
        for c in items
        if (
            c.get("verification_inspector_id") == inspector_id
            or (
                not c.get("verification_inspector_id")
                and c.get("assigned_inspector_id") == inspector_id
            )
        )
        and c.get("status") == "verification_assigned"
    ]
    rework_items = [
        c
        for c in items
        if c.get("assigned_inspector_id") == inspector_id
        and c.get("status") == "inspection_rework"
    ]
    completed_or_submitted = [
        c
        for c in items
        if c.get("status")
        in {
            "inspection_submitted",
            "inspection_verified",
            "team_assigned",
            "work_in_progress",
            "resolution_submitted",
            "verification_submitted",
            "resolved",
            "closed",
        }
    ]
    return {
        "inspector_id": inspector_id,
        "officer": officer_meta,
        "metrics": {
            "initial_pending": len(initial_inspections),
            "post_verification_pending": len(post_verifications),
            "rework_requested": len(rework_items),
            "completed_or_submitted": len(completed_or_submitted),
            "total_my_tasks": len(items),
        },
        "initial_inspections": initial_inspections,
        "post_verifications": post_verifications,
        "rework_items": rework_items,
        "all_tasks": items,
        "complaints": items,
    }


def build_team_dashboard_payload(
    team_meta: Optional[dict],
    items: list[dict],
) -> dict:
    assigned_orders = [c for c in items if c.get("status") == "team_assigned"]
    in_progress_orders = [c for c in items if c.get("status") == "work_in_progress"]
    rework_orders = [c for c in items if c.get("status") == "redressal_rework"]
    submitted_orders = [
        c
        for c in items
        if c.get("status")
        in {
            "resolution_submitted",
            "verification_assigned",
            "verification_submitted",
            "resolved",
            "closed",
        }
    ]
    active_count = len(assigned_orders) + len(in_progress_orders) + len(rework_orders)
    enriched_team = {**team_meta, "active_work_orders": active_count} if team_meta else None
    return {
        "team": enriched_team,
        "metrics": {
            "assigned": len(assigned_orders),
            "in_progress": len(in_progress_orders),
            "rework_required": len(rework_orders),
            "submitted_or_resolved": len(submitted_orders),
            "total_orders": len(items),
        },
        "assigned_orders": assigned_orders,
        "in_progress_orders": in_progress_orders,
        "rework_orders": rework_orders,
        "submitted_orders": submitted_orders,
        "all_orders": items,
        "complaints": items,
    }


async def _optional_officer_profile(session: AsyncSession, user: User) -> Optional[Officer]:
    res = await session.execute(select(Officer).where(Officer.user_id == user.id))
    off = res.scalars().first()
    if off and off.is_active:
        return off
    return None


async def _resolve_nodal_context(
    session: AsyncSession,
    current_user: User,
    requested_dept_id: Optional[uuid.UUID] = None,
) -> tuple[Optional[Officer], Optional[uuid.UUID]]:
    if current_user.role in {UserRole.ADMIN, UserRole.SUPER_ADMIN}:
        officer = await _optional_officer_profile(session, current_user)
        if requested_dept_id:
            return officer, requested_dept_id
        if officer:
            return officer, officer.department_id
        dept_res = await session.execute(
            select(Department.id)
            .where(Department.is_active.is_(True))
            .order_by(Department.name.asc())
            .limit(1)
        )
        return None, dept_res.scalar_one_or_none()

    nodal = await _get_officer_profile(session, current_user)
    if requested_dept_id and requested_dept_id != nodal.department_id:
        raise HTTPException(status_code=403, detail="Department access denied for Nodal Officer.")
    return nodal, nodal.department_id


async def _require_complaint_for_nodal(
    session: AsyncSession,
    current_user: User,
    complaint_id: uuid.UUID,
) -> tuple[Optional[Officer], Optional[uuid.UUID], Complaint]:
    complaint = await session.get(Complaint, complaint_id)
    if not complaint:
        raise HTTPException(status_code=404, detail="Complaint not found.")

    if current_user.role in {UserRole.ADMIN, UserRole.SUPER_ADMIN}:
        officer = await _optional_officer_profile(session, current_user)
        return officer, complaint.department_id, complaint

    nodal = await _get_officer_profile(session, current_user)
    if complaint.department_id != nodal.department_id:
        raise HTTPException(status_code=403, detail="Complaint belongs to another department.")
    return nodal, nodal.department_id, complaint


# ─── NODAL OFFICER ENDPOINTS ──────────────────────────────────────────────────

@router.get("/nodal/dashboard")
async def nodal_dashboard(
    department_id: Optional[uuid.UUID] = Query(default=None),
    current_user: User = Depends(require_nodal_officer),
    session: AsyncSession = Depends(get_async_session),
):
    _, dept_id = await _resolve_nodal_context(session, current_user, department_id)
    if not dept_id:
        return {
            "department_id": None,
            "department": None,
            "metrics": build_nodal_metrics([]),
            "complaints": [],
            "inspectors": [],
            "teams": [],
        }

    dept = await session.get(Department, dept_id)
    c_res = await session.execute(
        select(Complaint)
        .where(Complaint.department_id == dept_id)
        .order_by(Complaint.updated_at.desc(), Complaint.created_at.desc())
    )
    complaints = c_res.scalars().all()
    serialized = await _serialize_complaints(session, complaints)

    insp_active_counts: dict[str, int] = {}
    team_active_counts: dict[str, int] = {}
    for c in serialized:
        st = c["status"]
        aid = c.get("assigned_inspector_id")
        vid = c.get("verification_inspector_id")
        tid = c.get("assigned_team_id")
        if aid and st in {"inspection_assigned", "inspection_rework", "inspection_submitted"}:
            insp_active_counts[aid] = insp_active_counts.get(aid, 0) + 1
        if vid and st == "verification_assigned":
            insp_active_counts[vid] = insp_active_counts.get(vid, 0) + 1
        if tid and st in {"team_assigned", "work_in_progress", "redressal_rework", "resolution_submitted"}:
            team_active_counts[tid] = team_active_counts.get(tid, 0) + 1

    insp_res = await session.execute(
        select(Officer, User)
        .join(User, Officer.user_id == User.id)
        .where(
            Officer.department_id == dept_id,
            Officer.is_active.is_(True),
            Officer.officer_role == "inspection_officer",
        )
    )
    inspectors = []
    for off, u in insp_res.all():
        oid = str(off.id)
        active_load = insp_active_counts.get(oid, 0)
        inspectors.append(
            {
                "id": oid,
                "user_id": str(u.id),
                "name": u.name,
                "email": u.email,
                "employee_id": off.employee_id,
                "officer_role": off.officer_role,
                "designation": off.designation,
                "department_id": str(off.department_id),
                "is_active": off.is_active,
                "jurisdiction_wards": off.jurisdiction_wards or [],
                "active_inspections": active_load,
                "active_tasks": active_load,
            }
        )

    teams_res = await session.execute(
        select(Team).where(Team.department_id == dept_id, Team.is_active.is_(True))
    )
    team_rows = teams_res.scalars().all()
    lead_user_ids = {t.head_officer_id for t in team_rows if t.head_officer_id}
    lead_users_map: dict[uuid.UUID, User] = {}
    if lead_user_ids:
        u_res = await session.execute(select(User).where(User.id.in_(lead_user_ids)))
        lead_users_map = {u.id: u for u in u_res.scalars().all()}

    team_ids = {t.id for t in team_rows}
    fallback_leads: dict[uuid.UUID, str] = {}
    if team_ids:
        fl_res = await session.execute(
            select(Officer, User)
            .join(User, Officer.user_id == User.id)
            .where(Officer.team_id.in_(team_ids), Officer.officer_role == "team_lead")
        )
        for off, u in fl_res.all():
            if off.team_id and off.team_id not in fallback_leads:
                fallback_leads[off.team_id] = u.name

    teams = []
    for t in team_rows:
        tid = str(t.id)
        active_orders = team_active_counts.get(tid, 0)
        lead_name = (
            lead_users_map[t.head_officer_id].name
            if t.head_officer_id and t.head_officer_id in lead_users_map
            else fallback_leads.get(t.id)
        )
        teams.append(
            {
                "id": tid,
                "name": t.name,
                "code": t.code,
                "department_id": str(t.department_id),
                "is_active": t.is_active,
                "team_lead_name": lead_name,
                "active_work_orders": active_orders,
                "active_tasks": active_orders,
                "daily_capacity": t.daily_capacity,
                "ward_coverage": t.ward_coverage or [],
            }
        )

    dept_payload = (
        {
            "id": str(dept.id),
            "name": dept.name,
            "code": dept.code,
            "city": dept.city,
            "state": dept.state,
            "sla_high": dept.sla_high,
            "sla_medium": dept.sla_medium,
            "sla_low": dept.sla_low,
        }
        if dept
        else None
    )

    return {
        "department_id": str(dept_id),
        "department": dept_payload,
        "metrics": build_nodal_metrics(serialized),
        "complaints": serialized,
        "inspectors": inspectors,
        "teams": teams,
    }


@router.get("/nodal/complaints/{complaint_id}/history")
async def nodal_complaint_history(
    complaint_id: uuid.UUID,
    current_user: User = Depends(require_nodal_officer),
    session: AsyncSession = Depends(get_async_session),
):
    _, _, complaint = await _require_complaint_for_nodal(session, current_user, complaint_id)

    timeline_res = await session.execute(
        select(ComplaintTimeline)
        .where(ComplaintTimeline.complaint_id == complaint.id)
        .order_by(ComplaintTimeline.created_at.asc())
    )
    timeline_rows = timeline_res.scalars().all()
    audit_res = await session.execute(
        select(AuditLog)
        .where(AuditLog.entity_type == "complaint", AuditLog.entity_id == str(complaint.id))
        .order_by(AuditLog.created_at.asc())
    )
    audit_rows = audit_res.scalars().all()

    actor_user_ids = {t.changed_by for t in timeline_rows if t.changed_by}
    officer_lookup_ids: set[uuid.UUID] = set()
    team_lookup_ids: set[uuid.UUID] = set()
    if complaint.assigned_inspector_id:
        officer_lookup_ids.add(complaint.assigned_inspector_id)
    if complaint.assigned_team_id:
        team_lookup_ids.add(complaint.assigned_team_id)

    for log in audit_rows:
        details = log.details or {}
        for key in ("inspector_id", "verification_inspector_id"):
            if details.get(key):
                try:
                    officer_lookup_ids.add(uuid.UUID(str(details[key])))
                except ValueError:
                    pass
        if details.get("team_id"):
            try:
                team_lookup_ids.add(uuid.UUID(str(details["team_id"])))
            except ValueError:
                pass

    officers_map: dict[str, Officer] = {}
    if officer_lookup_ids:
        o_res = await session.execute(select(Officer).where(Officer.id.in_(officer_lookup_ids)))
        for off in o_res.scalars().all():
            officers_map[str(off.id)] = off
            if off.user_id:
                actor_user_ids.add(off.user_id)

    teams_map: dict[str, Team] = {}
    if team_lookup_ids:
        t_res = await session.execute(select(Team).where(Team.id.in_(team_lookup_ids)))
        for tm in t_res.scalars().all():
            teams_map[str(tm.id)] = tm

    users_map: dict[uuid.UUID, User] = {}
    if actor_user_ids:
        u_res = await session.execute(select(User).where(User.id.in_(actor_user_ids)))
        users_map = {u.id: u for u in u_res.scalars().all()}

    status_history = [
        {
            "id": str(item.id),
            "from_status": item.status_from,
            "to_status": item.status_to,
            "actor_role": item.actor_role,
            "remarks": item.notes or "",
            "notes": item.notes or "",
            "updated_by_name": users_map[item.changed_by].name
            if item.changed_by and item.changed_by in users_map
            else None,
            "created_at": item.created_at.isoformat() if item.created_at else None,
        }
        for item in timeline_rows
    ]

    audit_logs = []
    for log in audit_rows:
        details = dict(log.details or {})
        if not details.get("assignee_name"):
            insp_ref = details.get("inspector_id") or details.get("verification_inspector_id")
            if insp_ref and str(insp_ref) in officers_map:
                off = officers_map[str(insp_ref)]
                if off.user_id in users_map:
                    details["assignee_name"] = users_map[off.user_id].name
            elif details.get("team_id") and str(details["team_id"]) in teams_map:
                details["assignee_name"] = teams_map[str(details["team_id"])].name
        audit_logs.append(
            {
                "id": str(log.id),
                "action": log.action,
                "actor_role": log.actor_role,
                "details": details,
                "created_at": log.created_at.isoformat() if log.created_at else None,
            }
        )

    assigned_inspector_name = None
    if complaint.assigned_inspector_id and str(complaint.assigned_inspector_id) in officers_map:
        off = officers_map[str(complaint.assigned_inspector_id)]
        if off.user_id in users_map:
            assigned_inspector_name = users_map[off.user_id].name

    assigned_team_name = (
        teams_map[str(complaint.assigned_team_id)].name
        if complaint.assigned_team_id and str(complaint.assigned_team_id) in teams_map
        else None
    )

    return {
        "complaint_id": str(complaint.id),
        "complaint_number": complaint.complaint_number,
        "title": complaint.title,
        "status": complaint.status.value,
        "priority": complaint.priority.value,
        "sla_deadline": complaint.sla_deadline.isoformat() if complaint.sla_deadline else None,
        "created_at": complaint.created_at.isoformat() if complaint.created_at else None,
        "assigned_inspector_name": assigned_inspector_name,
        "assigned_team_name": assigned_team_name,
        "status_history": status_history,
        "audit_logs": audit_logs,
    }


@router.post("/nodal/complaints/{complaint_id}/assign-inspector")
async def nodal_assign_inspector(
    complaint_id: uuid.UUID,
    payload: AssignInspectorRequest,
    current_user: User = Depends(require_nodal_officer),
    session: AsyncSession = Depends(get_async_session),
):
    nodal, dept_id, complaint = await _require_complaint_for_nodal(session, current_user, complaint_id)

    inspector = await session.get(Officer, payload.inspector_id)
    if (
        not inspector
        or not inspector.is_active
        or inspector.department_id != dept_id
        or inspector.officer_role != "inspection_officer"
    ):
        raise HTTPException(status_code=400, detail="Selected inspection officer is invalid for this department.")

    old_status = complaint.status.value
    new_status = ComplaintStatus.INSPECTION_ASSIGNED.value
    if not is_valid_transition(old_status, new_status):
        raise HTTPException(status_code=400, detail=f"Cannot assign inspector from state '{old_status}'.")

    insp_user = await session.get(User, inspector.user_id)
    priority_suffix = _apply_assignment_priority(complaint, payload.priority) or ""
    complaint.status = ComplaintStatus.INSPECTION_ASSIGNED
    if nodal:
        complaint.nodal_officer_id = nodal.id
    complaint.assigned_inspector_id = inspector.id
    complaint.rework_reason = None
    _record_transition(
        session,
        complaint,
        old_status,
        new_status,
        current_user,
        (payload.notes or "Assigned site inspection to Inspection Officer.") + priority_suffix,
        "assign_inspector",
        {
            "inspector_id": str(inspector.id),
            "assignee_name": insp_user.name if insp_user else None,
            "priority": complaint.priority.value,
        },
    )
    await session.commit()
    return await _serialize_complaint(session, complaint)


@router.post("/nodal/complaints/{complaint_id}/review-inspection")
async def nodal_review_inspection(
    complaint_id: uuid.UUID,
    payload: ReviewInspectionRequest,
    current_user: User = Depends(require_nodal_officer),
    session: AsyncSession = Depends(get_async_session),
):
    _, dept_id, complaint = await _require_complaint_for_nodal(session, current_user, complaint_id)

    old_status = complaint.status.value
    if old_status != ComplaintStatus.INSPECTION_SUBMITTED.value:
        raise HTTPException(status_code=400, detail="Inspection proof must be submitted before review.")

    details: Optional[dict] = None
    if payload.decision == "approve":
        complaint.status = ComplaintStatus.INSPECTION_VERIFIED
        complaint.rework_reason = None
        note = payload.reason or "Nodal Officer verified site inspection proof."
    elif payload.decision == "rework":
        if not payload.reason or not payload.reason.strip():
            raise HTTPException(status_code=400, detail="A mandatory rework reason is required.")
        complaint.status = ComplaintStatus.INSPECTION_REWORK
        complaint.rework_reason = payload.reason.strip()
        note = f"Inspection returned for rework: {complaint.rework_reason}"
    else:
        if not payload.new_inspector_id:
            raise HTTPException(status_code=400, detail="new_inspector_id is required to reassign.")
        new_insp = await session.get(Officer, payload.new_inspector_id)
        if not new_insp or new_insp.department_id != dept_id or new_insp.officer_role != "inspection_officer":
            raise HTTPException(status_code=400, detail="Invalid replacement inspection officer.")
        insp_user = await session.get(User, new_insp.user_id)
        complaint.assigned_inspector_id = new_insp.id
        complaint.status = ComplaintStatus.INSPECTION_ASSIGNED
        complaint.rework_reason = payload.reason.strip() if payload.reason else "Reassigned to another inspector."
        note = f"Inspection reassigned: {complaint.rework_reason}"
        details = {
            "inspector_id": str(new_insp.id),
            "assignee_name": insp_user.name if insp_user else None,
        }

    _record_transition(
        session,
        complaint,
        old_status,
        complaint.status.value,
        current_user,
        note,
        f"review_inspection_{payload.decision}",
        details,
    )
    await session.commit()
    return await _serialize_complaint(session, complaint)


@router.post("/nodal/complaints/{complaint_id}/assign-team")
async def nodal_assign_team(
    complaint_id: uuid.UUID,
    payload: AssignTeamRequest,
    current_user: User = Depends(require_nodal_officer),
    session: AsyncSession = Depends(get_async_session),
):
    nodal, dept_id, complaint = await _require_complaint_for_nodal(session, current_user, complaint_id)

    team = await session.get(Team, payload.team_id)
    if not team or not team.is_active or team.department_id != dept_id:
        raise HTTPException(status_code=400, detail="Selected field team is invalid for this department.")

    old_status = complaint.status.value
    new_status = ComplaintStatus.TEAM_ASSIGNED.value
    if not is_valid_transition(old_status, new_status):
        raise HTTPException(status_code=400, detail=f"Cannot dispatch field team from state '{old_status}'.")

    priority_suffix = _apply_assignment_priority(complaint, payload.priority) or ""
    if nodal and not complaint.nodal_officer_id:
        complaint.nodal_officer_id = nodal.id
    complaint.assigned_team_id = team.id
    complaint.status = ComplaintStatus.TEAM_ASSIGNED
    complaint.rework_reason = None
    _record_transition(
        session,
        complaint,
        old_status,
        new_status,
        current_user,
        (payload.notes or f"Dispatched redressal work order to {team.name}.") + priority_suffix,
        "assign_team",
        {"team_id": str(team.id), "assignee_name": team.name, "priority": complaint.priority.value},
    )
    await session.commit()
    return await _serialize_complaint(session, complaint)


@router.post("/nodal/complaints/{complaint_id}/assign-verifier")
async def nodal_assign_verifier(
    complaint_id: uuid.UUID,
    payload: AssignInspectorRequest,
    current_user: User = Depends(require_nodal_officer),
    session: AsyncSession = Depends(get_async_session),
):
    _, dept_id, complaint = await _require_complaint_for_nodal(session, current_user, complaint_id)

    inspector = await session.get(Officer, payload.inspector_id)
    if not inspector or inspector.department_id != dept_id or inspector.officer_role != "inspection_officer":
        raise HTTPException(status_code=400, detail="Invalid verification inspector.")

    old_status = complaint.status.value
    new_status = ComplaintStatus.VERIFICATION_ASSIGNED.value
    if not is_valid_transition(old_status, new_status):
        raise HTTPException(status_code=400, detail=f"Cannot assign verification from state '{old_status}'.")

    insp_user = await session.get(User, inspector.user_id)
    priority_suffix = _apply_assignment_priority(complaint, payload.priority) or ""
    complaint.verification_inspector_id = inspector.id
    complaint.status = ComplaintStatus.VERIFICATION_ASSIGNED
    complaint.rework_reason = None
    _record_transition(
        session,
        complaint,
        old_status,
        new_status,
        current_user,
        (payload.notes or "Assigned post-repair verification visit.") + priority_suffix,
        "assign_verifier",
        {
            "verification_inspector_id": str(inspector.id),
            "assignee_name": insp_user.name if insp_user else None,
            "priority": complaint.priority.value,
        },
    )
    await session.commit()
    return await _serialize_complaint(session, complaint)


@router.post("/nodal/complaints/{complaint_id}/final-decision")
async def nodal_final_decision(
    complaint_id: uuid.UUID,
    payload: FinalDecisionRequest,
    current_user: User = Depends(require_nodal_officer),
    session: AsyncSession = Depends(get_async_session),
):
    _, dept_id, complaint = await _require_complaint_for_nodal(session, current_user, complaint_id)

    old_status = complaint.status.value
    if old_status != ComplaintStatus.VERIFICATION_SUBMITTED.value:
        raise HTTPException(status_code=400, detail="Post-repair verification proof must be submitted first.")

    details: Optional[dict] = None
    if payload.decision == "approve":
        complaint.status = ComplaintStatus.RESOLVED
        complaint.resolved_at = datetime.now(timezone.utc)
        complaint.rework_reason = None
        note = payload.reason or "Nodal Officer approved 3-way proof match and closed grievance."
    elif payload.decision == "rework_team":
        if not payload.reason or not payload.reason.strip():
            raise HTTPException(status_code=400, detail="A mandatory rework reason is required.")
        complaint.status = ComplaintStatus.REDRESSAL_REWORK
        complaint.rework_reason = payload.reason.strip()
        note = f"Returned to field team for rework: {complaint.rework_reason}"
    elif payload.decision == "reassign_team":
        if not payload.new_team_id:
            raise HTTPException(status_code=400, detail="new_team_id is required.")
        new_team = await session.get(Team, payload.new_team_id)
        if not new_team or new_team.department_id != dept_id:
            raise HTTPException(status_code=400, detail="Invalid replacement field team.")
        complaint.assigned_team_id = new_team.id
        complaint.status = ComplaintStatus.TEAM_ASSIGNED
        complaint.rework_reason = payload.reason.strip() if payload.reason else f"Reassigned to {new_team.name}."
        note = f"Redressal reassigned to {new_team.name}: {complaint.rework_reason}"
        details = {"team_id": str(new_team.id), "assignee_name": new_team.name}
    else:
        if payload.new_inspector_id:
            new_insp = await session.get(Officer, payload.new_inspector_id)
            if not new_insp or new_insp.department_id != dept_id or new_insp.officer_role != "inspection_officer":
                raise HTTPException(status_code=400, detail="Invalid replacement inspector.")
            insp_user = await session.get(User, new_insp.user_id)
            complaint.verification_inspector_id = new_insp.id
            details = {
                "verification_inspector_id": str(new_insp.id),
                "assignee_name": insp_user.name if insp_user else None,
            }
        complaint.status = ComplaintStatus.VERIFICATION_ASSIGNED
        complaint.rework_reason = payload.reason.strip() if payload.reason else "Re-verification requested by Nodal Officer."
        note = f"Sent back for re-verification: {complaint.rework_reason}"

    _record_transition(
        session,
        complaint,
        old_status,
        complaint.status.value,
        current_user,
        note,
        f"final_decision_{payload.decision}",
        details,
    )
    await session.commit()
    return await _serialize_complaint(session, complaint)


# ─── INSPECTION OFFICER ENDPOINTS (STRICT ISOLATION) ──────────────────────────

@router.get("/inspector/dashboard")
async def inspector_dashboard(
    current_user: User = Depends(require_inspection_officer),
    session: AsyncSession = Depends(get_async_session),
):
    inspector = await _get_officer_profile(session, current_user)
    dept = await session.get(Department, inspector.department_id)
    c_res = await session.execute(
        select(Complaint)
        .where(
            or_(
                Complaint.assigned_inspector_id == inspector.id,
                Complaint.verification_inspector_id == inspector.id,
            )
        )
        .order_by(Complaint.updated_at.desc(), Complaint.created_at.desc())
    )
    complaints = c_res.scalars().all()
    items = await _serialize_complaints(session, complaints)
    officer_meta = {
        "id": str(inspector.id),
        "user_id": str(current_user.id),
        "name": current_user.name,
        "email": current_user.email,
        "employee_id": inspector.employee_id,
        "officer_role": inspector.officer_role,
        "designation": inspector.designation,
        "department_id": str(inspector.department_id),
        "department_name": dept.name if dept else None,
        "jurisdiction_wards": inspector.jurisdiction_wards or [],
    }
    return build_inspector_dashboard_payload(str(inspector.id), officer_meta, items)


@router.post("/inspector/complaints/{complaint_id}/site-photos", status_code=status.HTTP_201_CREATED)
async def inspector_upload_site_photos(
    complaint_id: uuid.UUID,
    files: Optional[list[UploadFile]] = File(None),
    file: Optional[UploadFile] = File(None),
    latitude: float = Form(...),
    longitude: float = Form(...),
    gps_accuracy: Optional[float] = Form(None),
    gps_source: Optional[str] = Form("live_gps"),
    stage: str = Form("initial_inspection"),
    notes: Optional[str] = Form(""),
    submit_for_review: bool = Form(False),
    current_user: User = Depends(require_inspection_officer),
    session: AsyncSession = Depends(get_async_session),
):
    inspector = await _get_officer_profile(session, current_user)
    complaint = await session.get(Complaint, complaint_id)
    if not complaint:
        raise HTTPException(status_code=404, detail="Complaint not found.")

    is_verification = stage.strip().lower() == "final_verification"
    if is_verification:
        effective_verifier_id = complaint.verification_inspector_id or complaint.assigned_inspector_id
        if effective_verifier_id != inspector.id:
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail="Task isolation violation: this verification is not assigned to you.",
            )
        if complaint.status != ComplaintStatus.VERIFICATION_ASSIGNED:
            raise HTTPException(
                status_code=400,
                detail=f"Cannot upload verification photos from state '{complaint.status.value}'.",
            )
    else:
        if complaint.assigned_inspector_id != inspector.id:
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail="Task isolation violation: this inspection is not assigned to you.",
            )
        if complaint.status not in {ComplaintStatus.INSPECTION_ASSIGNED, ComplaintStatus.INSPECTION_REWORK}:
            raise HTTPException(
                status_code=400,
                detail=f"Cannot upload initial site photos from state '{complaint.status.value}'.",
            )

    uploads = await _collect_proof_files(files, file)
    if not uploads:
        raise HTTPException(status_code=400, detail="At least one geotagged site photo is required.")

    lat, lng, acc, src = _validate_gps_metadata(latitude, longitude, gps_accuracy, gps_source, required=True)
    device_meta = f"Inspection Officer Field Desk | gps_source={src}" + (f" | accuracy={acc}m" if acc is not None else "")
    media_type = MediaType.VERIFICATION_PHOTO if is_verification else MediaType.INSPECTION_PHOTO

    saved_media = []
    for upload in uploads:
        saved_media.append(
            await _save_proof_upload(
                session,
                complaint,
                current_user,
                media_type,
                upload,
                lat,
                lng,
                device_meta,
            )
        )

    dist = compute_distance_meters(complaint.latitude, complaint.longitude, lat, lng)
    clean_notes = (notes or "").strip()

    if submit_for_review and not is_verification:
        if not clean_notes:
            raise HTTPException(status_code=400, detail="Inspection observations/notes are required to submit for review.")
        old_status = complaint.status.value
        complaint.status = ComplaintStatus.INSPECTION_SUBMITTED
        complaint.rework_reason = None
        _record_transition(
            session,
            complaint,
            old_status,
            ComplaintStatus.INSPECTION_SUBMITTED.value,
            current_user,
            clean_notes,
            "submit_inspection_proof",
            {"photos": len(saved_media), "latitude": lat, "longitude": lng, "gps_source": src, "distance_meters": dist},
        )
    else:
        session.add(
            AuditLog(
                action="inspector_site_photos_uploaded",
                entity_type="complaint",
                entity_id=str(complaint.id),
                actor_id=current_user.id,
                actor_role=current_user.role.value,
                details={
                    "stage": "final_verification" if is_verification else "initial_inspection",
                    "photos": len(saved_media),
                    "latitude": lat,
                    "longitude": lng,
                    "gps_source": src,
                    "gps_accuracy_m": acc,
                    "distance_meters": dist,
                },
            )
        )

    await session.commit()
    return await _build_upload_response(session, complaint, saved_media)


@router.post("/inspector/complaints/{complaint_id}/submit-inspection")
async def inspector_submit_inspection(
    complaint_id: uuid.UUID,
    files: Optional[list[UploadFile]] = File(None),
    file: Optional[UploadFile] = File(None),
    notes: str = Form(...),
    latitude: float = Form(...),
    longitude: float = Form(...),
    gps_accuracy: Optional[float] = Form(None),
    gps_source: Optional[str] = Form("live_gps"),
    current_user: User = Depends(require_inspection_officer),
    session: AsyncSession = Depends(get_async_session),
):
    inspector = await _get_officer_profile(session, current_user)
    complaint = await session.get(Complaint, complaint_id)
    if not complaint:
        raise HTTPException(status_code=404, detail="Complaint not found.")
    if complaint.assigned_inspector_id != inspector.id:
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="Task isolation violation: this inspection is not assigned to you.",
        )

    old_status = complaint.status.value
    new_status = ComplaintStatus.INSPECTION_SUBMITTED.value
    if not is_valid_transition(old_status, new_status):
        raise HTTPException(status_code=400, detail=f"Cannot submit inspection from state '{old_status}'.")

    uploads = await _collect_proof_files(files, file)
    if not uploads:
        existing_res = await session.execute(
            select(ComplaintMedia).where(
                ComplaintMedia.complaint_id == complaint.id,
                ComplaintMedia.media_type == MediaType.INSPECTION_PHOTO,
            )
        )
        if not existing_res.scalars().first():
            raise HTTPException(status_code=400, detail="At least one geotagged inspection photo is required.")

    lat, lng, acc, src = _validate_gps_metadata(latitude, longitude, gps_accuracy, gps_source, required=True)
    device_meta = f"Inspection Officer Field Desk | gps_source={src}" + (f" | accuracy={acc}m" if acc is not None else "")
    for upload in uploads:
        await _save_proof_upload(
            session,
            complaint,
            current_user,
            MediaType.INSPECTION_PHOTO,
            upload,
            lat,
            lng,
            device_meta,
        )

    dist = compute_distance_meters(complaint.latitude, complaint.longitude, lat, lng)
    complaint.status = ComplaintStatus.INSPECTION_SUBMITTED
    complaint.rework_reason = None
    _record_transition(
        session,
        complaint,
        old_status,
        new_status,
        current_user,
        notes.strip(),
        "submit_inspection_proof",
        {
            "photos": len(uploads),
            "latitude": lat,
            "longitude": lng,
            "gps_source": src,
            "gps_accuracy_m": acc,
            "distance_meters": dist,
        },
    )
    await session.commit()
    return await _serialize_complaint(session, complaint)


@router.post("/inspector/complaints/{complaint_id}/submit-verification")
async def inspector_submit_verification(
    complaint_id: uuid.UUID,
    files: Optional[list[UploadFile]] = File(None),
    file: Optional[UploadFile] = File(None),
    verdict: str = Form(...),
    notes: str = Form(...),
    latitude: float = Form(...),
    longitude: float = Form(...),
    gps_accuracy: Optional[float] = Form(None),
    gps_source: Optional[str] = Form("live_gps"),
    current_user: User = Depends(require_inspection_officer),
    session: AsyncSession = Depends(get_async_session),
):
    inspector = await _get_officer_profile(session, current_user)
    complaint = await session.get(Complaint, complaint_id)
    if not complaint:
        raise HTTPException(status_code=404, detail="Complaint not found.")
    effective_verifier_id = complaint.verification_inspector_id or complaint.assigned_inspector_id
    if effective_verifier_id != inspector.id:
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="Task isolation violation: this verification is not assigned to you.",
        )

    norm_verdict = verdict.strip().lower()
    if norm_verdict == "incomplete":
        norm_verdict = "rework"
    if norm_verdict not in {"verified", "rework"}:
        raise HTTPException(status_code=400, detail="Verdict must be 'verified' or 'rework'.")

    old_status = complaint.status.value
    target = (
        ComplaintStatus.VERIFICATION_SUBMITTED
        if norm_verdict == "verified"
        else ComplaintStatus.REDRESSAL_REWORK
    )
    if not is_valid_transition(old_status, target.value):
        raise HTTPException(status_code=400, detail=f"Cannot submit verification from state '{old_status}'.")

    uploads = await _collect_proof_files(files, file)
    if not uploads:
        existing_res = await session.execute(
            select(ComplaintMedia).where(
                ComplaintMedia.complaint_id == complaint.id,
                ComplaintMedia.media_type == MediaType.VERIFICATION_PHOTO,
            )
        )
        if not existing_res.scalars().first():
            raise HTTPException(status_code=400, detail="At least one geotagged verification photo is required.")

    lat, lng, acc, src = _validate_gps_metadata(latitude, longitude, gps_accuracy, gps_source, required=True)
    device_meta = f"Inspection Officer Post-Repair Verification | gps_source={src}" + (
        f" | accuracy={acc}m" if acc is not None else ""
    )
    for upload in uploads:
        await _save_proof_upload(
            session,
            complaint,
            current_user,
            MediaType.VERIFICATION_PHOTO,
            upload,
            lat,
            lng,
            device_meta,
        )

    complaint.status = target
    complaint.rework_reason = None if norm_verdict == "verified" else notes.strip()
    _record_transition(
        session,
        complaint,
        old_status,
        target.value,
        current_user,
        notes.strip(),
        "submit_verification_proof",
        {
            "verdict": norm_verdict,
            "photos": len(uploads),
            "latitude": lat,
            "longitude": lng,
            "gps_source": src,
            "gps_accuracy_m": acc,
        },
    )
    await session.commit()
    return await _serialize_complaint(session, complaint)


# ─── FIELD TEAM LEAD ENDPOINTS (STRICT TEAM ISOLATION) ────────────────────────

@router.get("/team/dashboard")
async def team_dashboard(
    current_user: User = Depends(require_team_lead),
    session: AsyncSession = Depends(get_async_session),
):
    lead = await _get_officer_profile(session, current_user)
    if not lead.team_id:
        raise HTTPException(status_code=403, detail="Team Lead is not assigned to an active field team.")

    team = await session.get(Team, lead.team_id)
    dept = await session.get(Department, team.department_id) if team else None
    c_res = await session.execute(
        select(Complaint)
        .where(Complaint.assigned_team_id == lead.team_id)
        .order_by(Complaint.updated_at.desc(), Complaint.created_at.desc())
    )
    complaints = c_res.scalars().all()
    items = await _serialize_complaints(session, complaints)
    team_meta = (
        {
            "id": str(team.id),
            "name": team.name,
            "code": team.code,
            "department_id": str(team.department_id),
            "department_name": dept.name if dept else None,
            "daily_capacity": team.daily_capacity,
            "ward_coverage": team.ward_coverage or [],
        }
        if team
        else None
    )
    return build_team_dashboard_payload(team_meta, items)


@router.post("/team/complaints/{complaint_id}/start-work")
async def team_start_work(
    complaint_id: uuid.UUID,
    payload: Optional[StartWorkRequest] = Body(default=None),
    current_user: User = Depends(require_team_lead),
    session: AsyncSession = Depends(get_async_session),
):
    lead = await _get_officer_profile(session, current_user)
    complaint = await session.get(Complaint, complaint_id)
    if not complaint:
        raise HTTPException(status_code=404, detail="Complaint not found.")
    if not lead.team_id or complaint.assigned_team_id != lead.team_id:
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="Task isolation violation: this work order belongs to another team.",
        )

    old_status = complaint.status.value
    new_status = ComplaintStatus.WORK_IN_PROGRESS.value
    if not is_valid_transition(old_status, new_status):
        raise HTTPException(status_code=400, detail=f"Cannot start work from state '{old_status}'.")

    complaint.status = ComplaintStatus.WORK_IN_PROGRESS
    start_notes = (payload.notes or "").strip() if payload else ""
    _record_transition(
        session,
        complaint,
        old_status,
        new_status,
        current_user,
        start_notes or "Field team mobilized on site and began redressal work.",
        "team_start_work",
    )
    await session.commit()
    return await _serialize_complaint(session, complaint)


async def _handle_team_resolution_upload(
    complaint_id: uuid.UUID,
    files: Optional[list[UploadFile]],
    file: Optional[UploadFile],
    atr_notes: Optional[str],
    remarks: Optional[str],
    materials_used: Optional[str],
    latitude: Optional[float],
    longitude: Optional[float],
    gps_accuracy: Optional[float],
    gps_source: Optional[str],
    submit_for_verification: bool,
    current_user: User,
    session: AsyncSession,
) -> dict:
    lead = await _get_officer_profile(session, current_user)
    complaint = await session.get(Complaint, complaint_id)
    if not complaint:
        raise HTTPException(status_code=404, detail="Complaint not found.")
    if not lead.team_id or complaint.assigned_team_id != lead.team_id:
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="Task isolation violation: this work order belongs to another team.",
        )

    if complaint.status not in {
        ComplaintStatus.TEAM_ASSIGNED,
        ComplaintStatus.WORK_IN_PROGRESS,
        ComplaintStatus.REDRESSAL_REWORK,
    }:
        raise HTTPException(
            status_code=400,
            detail=f"Cannot upload resolution proof from state '{complaint.status.value}'.",
        )

    uploads = await _collect_proof_files(files, file)
    if not uploads:
        existing_res = await session.execute(
            select(ComplaintMedia).where(
                ComplaintMedia.complaint_id == complaint.id,
                ComplaintMedia.media_type == MediaType.RESOLUTION_PHOTO,
            )
        )
        if not submit_for_verification or not existing_res.scalars().first():
            raise HTTPException(
                status_code=400,
                detail="At least one after-repair resolution proof photo is required.",
            )

    clean_notes = (atr_notes or remarks or "").strip()
    clean_materials = (materials_used or "").strip()
    if submit_for_verification and not clean_notes:
        raise HTTPException(status_code=400, detail="Action Taken Report (ATR) notes are required.")

    lat, lng, acc, src = _validate_gps_metadata(
        latitude,
        longitude,
        gps_accuracy,
        gps_source,
        required=submit_for_verification,
    )
    device_meta = f"Field Team Lead Execution Desk | gps_source={src}" + (
        f" | accuracy={acc}m" if acc is not None else ""
    )
    saved_media = []
    for upload in uploads:
        saved_media.append(
            await _save_proof_upload(
                session,
                complaint,
                current_user,
                MediaType.RESOLUTION_PHOTO,
                upload,
                lat,
                lng,
                device_meta,
            )
        )

    old_status = complaint.status.value
    dist = compute_distance_meters(complaint.latitude, complaint.longitude, lat, lng)
    if clean_notes:
        complaint.resolution_remarks = (
            f"{clean_notes} [Materials: {clean_materials}]" if clean_materials else clean_notes
        )

    if not submit_for_verification:
        if complaint.status in {ComplaintStatus.TEAM_ASSIGNED, ComplaintStatus.REDRESSAL_REWORK}:
            complaint.status = ComplaintStatus.WORK_IN_PROGRESS
            _record_transition(
                session,
                complaint,
                old_status,
                ComplaintStatus.WORK_IN_PROGRESS.value,
                current_user,
                clean_notes or f"Uploaded {len(uploads)} resolution proof photo(s) while work is in progress.",
                "team_resolution_proof_staged",
                {"photos": len(uploads), "latitude": lat, "longitude": lng, "materials_used": clean_materials or None},
            )
        else:
            session.add(
                AuditLog(
                    action="team_resolution_proof_staged",
                    entity_type="complaint",
                    entity_id=str(complaint.id),
                    actor_id=current_user.id,
                    actor_role=current_user.role.value,
                    details={"photos": len(uploads), "latitude": lat, "longitude": lng},
                )
            )
        await session.commit()
        return await _build_upload_response(session, complaint, saved_media)

    target = (
        ComplaintStatus.VERIFICATION_ASSIGNED
        if complaint.assigned_inspector_id
        else ComplaintStatus.RESOLUTION_SUBMITTED
    )
    complaint.rework_reason = None
    complaint.status = target
    if complaint.assigned_inspector_id and not complaint.verification_inspector_id:
        complaint.verification_inspector_id = complaint.assigned_inspector_id

    _record_transition(
        session,
        complaint,
        old_status,
        target.value,
        current_user,
        clean_notes,
        "team_submit_resolution",
        {
            "photos": len(uploads),
            "latitude": lat,
            "longitude": lng,
            "gps_source": src,
            "gps_accuracy_m": acc,
            "distance_meters": dist,
            "materials_used": clean_materials or None,
        },
    )
    await session.commit()
    return await _build_upload_response(session, complaint, saved_media)


@router.post("/team/complaints/{complaint_id}/resolution-proof", status_code=status.HTTP_201_CREATED)
async def team_upload_resolution_proof(
    complaint_id: uuid.UUID,
    files: Optional[list[UploadFile]] = File(None),
    file: Optional[UploadFile] = File(None),
    atr_notes: Optional[str] = Form(None),
    remarks: Optional[str] = Form(None),
    materials_used: Optional[str] = Form(None),
    latitude: Optional[float] = Form(None),
    longitude: Optional[float] = Form(None),
    gps_accuracy: Optional[float] = Form(None),
    gps_source: Optional[str] = Form("live_gps"),
    submit_for_verification: bool = Form(True),
    current_user: User = Depends(require_team_lead),
    session: AsyncSession = Depends(get_async_session),
):
    return await _handle_team_resolution_upload(
        complaint_id=complaint_id,
        files=files,
        file=file,
        atr_notes=atr_notes,
        remarks=remarks,
        materials_used=materials_used,
        latitude=latitude,
        longitude=longitude,
        gps_accuracy=gps_accuracy,
        gps_source=gps_source,
        submit_for_verification=submit_for_verification,
        current_user=current_user,
        session=session,
    )


@router.post("/team/complaints/{complaint_id}/submit-resolution")
async def team_submit_resolution(
    complaint_id: uuid.UUID,
    files: Optional[list[UploadFile]] = File(None),
    file: Optional[UploadFile] = File(None),
    atr_notes: Optional[str] = Form(None),
    remarks: Optional[str] = Form(None),
    materials_used: Optional[str] = Form(None),
    latitude: Optional[float] = Form(None),
    longitude: Optional[float] = Form(None),
    gps_accuracy: Optional[float] = Form(None),
    gps_source: Optional[str] = Form("live_gps"),
    current_user: User = Depends(require_team_lead),
    session: AsyncSession = Depends(get_async_session),
):
    return await _handle_team_resolution_upload(
        complaint_id=complaint_id,
        files=files,
        file=file,
        atr_notes=atr_notes,
        remarks=remarks,
        materials_used=materials_used,
        latitude=latitude,
        longitude=longitude,
        gps_accuracy=gps_accuracy,
        gps_source=gps_source,
        submit_for_verification=True,
        current_user=current_user,
        session=session,
    )
