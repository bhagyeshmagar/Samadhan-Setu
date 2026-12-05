"""
notification_service.py — Event-Driven Notification Dispatcher for Samadhan Setu
Provides asynchronous SMTP email alerts and civic communications without commercial SaaS dependencies.
Supports standard SMTP (NIC Mail, Gmail App Passwords, local Postfix/Sendmail) with graceful console fallback.
"""
import asyncio
import logging
import smtplib
from email.mime.multipart import MIMEMultipart
from email.mime.text import MIMEText
from typing import Optional

from app.config import settings

logger = logging.getLogger("samadhan.notifications")


def _send_smtp_sync(to_email: str, subject: str, body_text: str, body_html: Optional[str] = None) -> bool:
    """Synchronous SMTP email delivery."""
    if not settings.SMTP_HOST:
        logger.info(
            f"[NOTIFICATION CONSOLE DISPATCH] To: {to_email} | Subject: {subject} | Body: {body_text}"
        )
        return True

    try:
        msg = MIMEMultipart("alternative")
        msg["From"] = f"Samadhan Setu <{settings.SMTP_FROM_EMAIL}>"
        msg["To"] = to_email
        msg["Subject"] = f"[Samadhan Setu] {subject}"

        part_text = MIMEText(body_text, "plain", "utf-8")
        msg.attach(part_text)

        if body_html:
            part_html = MIMEText(body_html, "html", "utf-8")
            msg.attach(part_html)

        server = smtplib.SMTP(settings.SMTP_HOST, settings.SMTP_PORT, timeout=10)
        if settings.SMTP_TLS:
            server.starttls()
        if settings.SMTP_USER and settings.SMTP_PASSWORD:
            server.login(settings.SMTP_USER, settings.SMTP_PASSWORD)
        server.send_message(msg)
        server.quit()
        logger.info(f"Notification email dispatched successfully to {to_email} via {settings.SMTP_HOST}.")
        return True
    except Exception as exc:
        logger.warning(f"Failed to dispatch email to {to_email} via SMTP ({exc}). Logged to console.")
        return False


async def dispatch_notification(
    to_email: str,
    subject: str,
    body_text: str,
    body_html: Optional[str] = None,
) -> bool:
    """Dispatch an email notification asynchronously in a background thread."""
    if not to_email:
        return False
    return await asyncio.to_thread(_send_smtp_sync, to_email, subject, body_text, body_html)


def _build_stage_email_html(
    complaint_number: str,
    stage_label: str,
    title: str,
    details: str,
) -> str:
    """Build clean HTML email for automated grievance stage updates."""
    import html

    safe_num = html.escape(str(complaint_number or ""))
    safe_stage = html.escape(str(stage_label or "Updated"))
    safe_title = html.escape(str(title or "Civic Grievance"))
    safe_details = html.escape(str(details or "")).replace("\n", "<br/>")
    return f"""<!DOCTYPE html>
<html>
  <body style="margin:0;padding:24px;background:#f5f7fa;font-family:Arial,Helvetica,sans-serif;color:#1c2b4a;">
    <div style="max-width:560px;margin:0 auto;background:#ffffff;border:1px solid #e2e8f0;border-radius:12px;overflow:hidden;">
      <div style="background:#003580;padding:18px 24px;color:#ffffff;">
        <div style="font-size:12px;letter-spacing:0.08em;text-transform:uppercase;opacity:0.85;">Samadhan Setu · Civic Redressal</div>
        <div style="font-size:18px;font-weight:700;margin-top:4px;">Grievance #{safe_num} — {safe_stage}</div>
      </div>
      <div style="padding:22px 24px;font-size:14px;line-height:1.6;">
        <p style="margin:0 0 12px 0;">Dear Citizen,</p>
        <p style="margin:0 0 12px 0;"><strong>Subject:</strong> {safe_title}</p>
        <p style="margin:0 0 16px 0;">{safe_details}</p>
        <p style="margin:0;font-size:12px;color:#4a5568;">You can track full status history, verified field photos, and SLA timelines anytime in the Samadhan Setu web portal or Android app.</p>
      </div>
      <div style="background:#eef2f8;padding:12px 24px;font-size:11px;color:#4a5568;border-top:1px solid #e2e8f0;">
        Automated Notification · Samadhan Setu Municipal Administration
      </div>
    </div>
  </body>
</html>"""


async def notify_stage_update(
    to_email: str,
    complaint_number: str,
    title: str,
    stage_status: str,
    notes: Optional[str] = None,
) -> bool:
    """Automatically dispatch an HTML + plain-text email when a grievance reaches a new stage."""
    stage_label = (stage_status or "updated").replace("_", " ").title()
    subject = f"Grievance #{complaint_number} — {stage_label}"
    note_line = f"\nOfficer / System Note: {notes}" if notes else ""
    text = (
        f"Dear Citizen,\n\n"
        f"Your grievance '{title}' (#{complaint_number}) has progressed to stage: {stage_label}.{note_line}\n\n"
        f"Log in to Samadhan Setu (Web or Android app) to view full status history, inspection proof, and SLA updates.\n\n"
        f"Samadhan Setu Municipal Administration"
    )
    html_body = _build_stage_email_html(
        complaint_number=complaint_number,
        stage_label=stage_label,
        title=title,
        details=f"Your grievance has moved to stage: {stage_label}." + (f"\nNote: {notes}" if notes else ""),
    )
    return await dispatch_notification(to_email, subject, text, body_html=html_body)


def schedule_citizen_stage_email(
    citizen_id,
    complaint_number: Optional[str],
    title: str,
    stage_status: str,
    notes: Optional[str] = None,
) -> None:
    """Fire-and-forget async email dispatch looking up the citizen's email safely out-of-band."""
    if not citizen_id:
        return

    async def _runner():
        try:
            from app.db.session import AsyncSessionLocal
            from app.models.orm import User

            async with AsyncSessionLocal() as bg_session:
                citizen = await bg_session.get(User, citizen_id)
                if citizen and citizen.email:
                    await notify_stage_update(
                        to_email=citizen.email,
                        complaint_number=complaint_number or str(citizen_id)[:8],
                        title=title,
                        stage_status=stage_status,
                        notes=notes,
                    )
        except Exception as exc:
            logger.warning(f"Background citizen stage email skipped: {exc}")

    try:
        loop = asyncio.get_running_loop()
        loop.create_task(_runner())
    except RuntimeError:
        logger.debug("No running event loop; skipping async citizen stage email.")


async def notify_complaint_lodged(to_email: str, complaint_number: str, title: str):
    subject = f"Grievance Lodged Successfully (#{complaint_number})"
    text = (
        f"Dear Citizen,\n\n"
        f"Your grievance '{title}' has been registered in the Samadhan Setu civic system.\n"
        f"Reference Number: {complaint_number}\n"
        f"You will automatically receive email and app notifications at every stage of inspection and resolution.\n\n"
        f"Samadhan Setu Municipal Administration"
    )
    html_body = _build_stage_email_html(
        complaint_number=complaint_number,
        stage_label="Registered",
        title=title,
        details="Your grievance has been registered and routed to the concerned municipal department. You will automatically receive notifications at every stage of resolution.",
    )
    await dispatch_notification(to_email, subject, text, body_html=html_body)


async def notify_complaint_resolved(to_email: str, complaint_number: str, resolution_remarks: str):
    subject = f"Grievance Resolved (#{complaint_number})"
    text = (
        f"Dear Citizen,\n\n"
        f"Your grievance #{complaint_number} has been marked as RESOLVED by the field officer.\n"
        f"Resolution Remarks: {resolution_remarks}\n\n"
        f"Please log in to inspect field proof photos and rate the resolution, or lodge a Level-1 Appeal within 7 days if unsatisfied.\n\n"
        f"Samadhan Setu Municipal Administration"
    )
    html_body = _build_stage_email_html(
        complaint_number=complaint_number,
        stage_label="Resolved",
        title=f"Grievance #{complaint_number}",
        details=f"Your grievance has been marked as RESOLVED.\nResolution Remarks: {resolution_remarks}\nPlease log in to review field proof photos, rate the resolution, or file an appeal if needed.",
    )
    await dispatch_notification(to_email, subject, text, body_html=html_body)


async def notify_sla_warning(to_email: str, complaint_number: str):
    subject = f"SLA Urgency Alert (#{complaint_number})"
    text = (
        f"Dear Citizen,\n\n"
        f"Your grievance #{complaint_number} has reached 75% of its statutory resolution window.\n"
        f"An automated SLA escalation reminder has been dispatched to the assigned departmental authorities.\n\n"
        f"Samadhan Setu Autonomous SLA Monitor"
    )
    html_body = _build_stage_email_html(
        complaint_number=complaint_number,
        stage_label="SLA Urgency Alert",
        title=f"Grievance #{complaint_number}",
        details="Your grievance has reached 75% of its statutory SLA window. An automated escalation reminder has been sent to departmental authorities.",
    )
    await dispatch_notification(to_email, subject, text, body_html=html_body)


def normalize_whatsapp_phone(phone: Optional[str]) -> Optional[str]:
    """Normalize a phone string into E.164 digits without a leading '+'."""
    if not phone:
        return None
    digits = "".join(ch for ch in str(phone) if ch.isdigit())
    if len(digits) == 10:
        digits = f"91{digits}"
    if 10 <= len(digits) <= 15:
        return digits
    return None


def build_whatsapp_fallback_url(phone: Optional[str], message: str) -> Optional[str]:
    """Build a safe wa.me click-to-send fallback URL."""
    from urllib.parse import quote

    digits = normalize_whatsapp_phone(phone)
    if not digits:
        return None
    return f"https://wa.me/{digits}?text={quote(message[:1500])}"


def _send_whatsapp_sync(to_phone: str, message: str) -> dict:
    """Dispatch a text message via Meta WhatsApp Cloud API with click-to-send fallback."""
    import json
    import urllib.request
    import urllib.error

    digits = normalize_whatsapp_phone(to_phone)
    if not digits:
        return {"ok": False, "status": "failed", "error": "Invalid WhatsApp phone number"}

    fallback_url = build_whatsapp_fallback_url(digits, message)
    if not settings.WHATSAPP_ACCESS_TOKEN or not settings.WHATSAPP_PHONE_NUMBER_ID:
        logger.info(f"[WHATSAPP FALLBACK READY] To: {digits} | URL generated")
        return {
            "ok": True,
            "mode": "fallback",
            "status": "fallback_ready",
            "fallback_url": fallback_url,
            "provider_message_id": None,
        }

    url = (
        f"https://graph.facebook.com/{settings.WHATSAPP_GRAPH_VERSION}/"
        f"{settings.WHATSAPP_PHONE_NUMBER_ID}/messages"
    )
    payload = json.dumps({
        "messaging_product": "whatsapp",
        "recipient_type": "individual",
        "to": digits,
        "type": "text",
        "text": {"preview_url": False, "body": message[:4096]},
    }).encode("utf-8")

    req = urllib.request.Request(
        url,
        data=payload,
        headers={
            "Authorization": f"Bearer {settings.WHATSAPP_ACCESS_TOKEN}",
            "Content-Type": "application/json",
        },
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=10) as resp:
            data = json.loads(resp.read().decode("utf-8"))
            msg_id = (data.get("messages") or [{}])[0].get("id")
            return {
                "ok": True,
                "mode": "cloud_api",
                "status": "sent",
                "provider_message_id": msg_id,
                "fallback_url": fallback_url,
            }
    except urllib.error.HTTPError as exc:
        detail = exc.read().decode("utf-8", errors="ignore")
        logger.warning(f"Meta WhatsApp Cloud API error ({exc.code}): {detail}")
        return {
            "ok": False,
            "mode": "cloud_api",
            "status": "failed",
            "error": f"WhatsApp Cloud API HTTP {exc.code}",
            "fallback_url": fallback_url,
        }
    except Exception as exc:
        logger.warning(f"Failed to send WhatsApp message via Cloud API: {exc}")
        return {
            "ok": False,
            "mode": "cloud_api",
            "status": "failed",
            "error": str(exc),
            "fallback_url": fallback_url,
        }


async def dispatch_whatsapp_notification(to_phone: str, message: str) -> dict:
    """Send a WhatsApp alert asynchronously via Meta Cloud API or return fallback URL."""
    return await asyncio.to_thread(_send_whatsapp_sync, to_phone, message)


NOTIFICATION_EVENTS = [
    {
        "key": "complaint_lodged",
        "label": "Grievance Lodged Confirmation",
        "description": "Confirmation receipt when a new civic grievance is registered and routed to a department.",
    },
    {
        "key": "assignment",
        "label": "Inspector & Field Team Assignments",
        "description": "Alerts when an inspection officer, field repair squad, or post-repair verifier is assigned or reassigned.",
    },
    {
        "key": "status_resolution",
        "label": "Status Updates & Final Resolution",
        "description": "Progress milestones, field inspection submissions, proof uploads, and final approved resolutions.",
    },
    {
        "key": "sla_escalation",
        "label": "SLA Deadline Warnings & Escalations",
        "description": "Urgent alerts when a grievance crosses 75% of its statutory resolution window or breaches SLA.",
    },
    {
        "key": "appeal_adjudication",
        "label": "Appeal Submission & Adjudication Decisions",
        "description": "Notifications when a citizen files an appeal or a supervisor issues an appellate ruling.",
    },
]
VALID_NOTIFICATION_EVENT_KEYS = [e["key"] for e in NOTIFICATION_EVENTS]


def is_whatsapp_cloud_configured() -> bool:
    return bool(
        settings.WHATSAPP_ACCESS_TOKEN
        and settings.WHATSAPP_ACCESS_TOKEN.strip()
        and settings.WHATSAPP_PHONE_NUMBER_ID
        and settings.WHATSAPP_PHONE_NUMBER_ID.strip()
    )


def get_notification_capabilities() -> dict:
    return {
        "gmail_oauth_supported": True,
        "whatsapp_cloud_configured": is_whatsapp_cloud_configured(),
        "whatsapp_fallback_supported": True,
    }


def is_valid_email(email: Optional[str]) -> bool:
    import re

    clean = str(email or "").strip()
    if not clean or len(clean) > 254 or "\r" in clean or "\n" in clean:
        return False
    return bool(re.match(r"^[^\s@]+@[^\s@]+\.[^\s@]{2,}$", clean))


def infer_event_type_from_title(title: Optional[str]) -> str:
    lower = str(title or "").lower()
    if "appeal" in lower or "adjudicat" in lower:
        return "appeal_adjudication"
    if any(k in lower for k in ("sla", "escalat", "breach", "overdue")):
        return "sla_escalation"
    if any(k in lower for k in ("registered", "lodged", "new grievance intake")):
        return "complaint_lodged"
    if any(k in lower for k in ("assign", "work order", "rework", "verification assigned", "re-verification")):
        return "assignment"
    return "status_resolution"


def build_channel_payload(
    *,
    event_type: str = "status_resolution",
    title: Optional[str] = None,
    body: Optional[str] = None,
    complaint_number: Optional[str] = None,
    recipient_name: Optional[str] = None,
) -> dict:
    event_label = next((e["label"] for e in NOTIFICATION_EVENTS if e["key"] == event_type), "Grievance Update")
    clean_title = str(title or event_label).replace("\r", " ").replace("\n", " ").strip()[:240]
    subject = clean_title if clean_title.startswith("[Samadhan Setu]") else f"[Samadhan Setu] {clean_title}"
    greeting = f"Dear {recipient_name}," if recipient_name else "Hello,"
    clean_body = str(body or "").strip()
    ref_line = f"Grievance Reference: {complaint_number}\n" if complaint_number else ""

    text_body = "\n".join([
        greeting,
        "",
        clean_body,
        "",
        f"{ref_line}Event Category: {event_label}",
        "Portal: Samadhan Setu — Civic Grievance Redressal System",
    ])
    html_body = _build_stage_email_html(
        complaint_number=complaint_number or "N/A",
        stage_label=event_label,
        title=clean_title,
        details=clean_body,
    )
    wa_lines = [f"*Samadhan Setu — {clean_title}*"]
    if complaint_number:
        wa_lines.append(f"Ref: {complaint_number}")
    if clean_body:
        wa_lines.append(clean_body)
    wa_lines.append(f"Category: {event_label}")
    return {
        "subject": subject,
        "text_body": text_body,
        "html_body": html_body,
        "whatsapp_text": "\n".join(wa_lines),
        "event_label": event_label,
    }


def _send_gmail_api_sync(
    *,
    access_token: str,
    to_email: str,
    subject: str,
    text_body: str,
    html_body: Optional[str] = None,
) -> dict:
    import base64
    from email.mime.multipart import MIMEMultipart
    from email.mime.text import MIMEText
    import json
    import urllib.error
    import urllib.request

    if not access_token or not isinstance(access_token, str):
        return {
            "ok": False,
            "status": "failed",
            "provider_message_id": None,
            "error": "Connect your Google account with Sign in with Google before sending via Gmail.",
            "auth_expired": False,
        }
    if not is_valid_email(to_email):
        return {
            "ok": False,
            "status": "failed",
            "provider_message_id": None,
            "error": "Recipient email address is invalid.",
            "auth_expired": False,
        }

    msg = MIMEMultipart("alternative")
    msg["To"] = str(to_email).replace("\r", "").replace("\n", "").strip()
    msg["Subject"] = str(subject).replace("\r", " ").replace("\n", " ").strip()[:240]
    msg.attach(MIMEText(text_body or "", "plain", "utf-8"))
    msg.attach(MIMEText(html_body or text_body or "", "html", "utf-8"))
    raw_b64 = base64.urlsafe_b64encode(msg.as_bytes()).decode("ascii").rstrip("=")

    req = urllib.request.Request(
        "https://gmail.googleapis.com/gmail/v1/users/me/messages/send",
        data=json.dumps({"raw": raw_b64}).encode("utf-8"),
        headers={
            "Authorization": f"Bearer {access_token.strip()}",
            "Content-Type": "application/json",
        },
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=12) as resp:
            data = json.loads(resp.read().decode("utf-8"))
            return {
                "ok": True,
                "status": "sent",
                "provider_message_id": data.get("id"),
                "error": None,
                "auth_expired": False,
            }
    except urllib.error.HTTPError as exc:
        raw_err = exc.read().decode("utf-8", errors="ignore")
        try:
            err_msg = json.loads(raw_err).get("error", {}).get("message")
        except Exception:
            err_msg = None
        if not err_msg:
            err_msg = (
                "Your Google session expired. Please reconnect with Sign in with Google."
                if exc.code == 401
                else f"Gmail API returned HTTP {exc.code}"
            )
        return {
            "ok": False,
            "status": "failed",
            "provider_message_id": None,
            "error": err_msg,
            "auth_expired": exc.code in (401, 403),
        }
    except Exception as exc:
        return {
            "ok": False,
            "status": "failed",
            "provider_message_id": None,
            "error": str(exc) or "Unable to reach Gmail API.",
            "auth_expired": False,
        }


async def dispatch_gmail_api_message(
    *,
    access_token: str,
    to_email: str,
    subject: str,
    text_body: str,
    html_body: Optional[str] = None,
) -> dict:
    """Dispatch an email via the caller's Gmail OAuth access token."""
    return await asyncio.to_thread(
        _send_gmail_api_sync,
        access_token=access_token,
        to_email=to_email,
        subject=subject,
        text_body=text_body,
        html_body=html_body,
    )

