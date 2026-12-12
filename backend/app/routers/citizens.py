"""
Citizens Router — PostgreSQL edition.
Handles complaint submission, tracking, uploads, upvotes, and feedback.

IMPORTANT: ALL fixed-path routes (e.g. /my, /public/feed, /preview-ai,
/check-similar) MUST be declared BEFORE parameterised routes (/{complaint_id})
otherwise Starlette's path-matching will match the fixed segments as a path
parameter and return 405 Method Not Allowed for the wrong HTTP method.
"""
from __future__ import annotations

import os
import uuid
from typing import List, Optional, Any, Dict
from datetime import datetime, timezone, timedelta

from fastapi import (
    APIRouter, Depends, HTTPException, status,
    Query, File, UploadFile, BackgroundTasks, Request,
)
from pydantic import BaseModel, Field
from sqlalchemy import select, update, func
from sqlalchemy.ext.asyncio import AsyncSession

from ..db.session import get_async_session, get_db_session
from ..auth import get_current_user, get_current_user_optional
from ..models.orm import User, Complaint, CitizenFeedback, AuditLog, ComplaintVote, ComplaintComment
from ..models.orm.audit import Notification
from ..models.orm.enums import ComplaintStatus, ComplaintPriority, UserRole, VoteType, MediaType, NotificationType
from ..repositories.complaint_repo import ComplaintRepository
from ..repositories.department_repo import DepartmentRepository
from ..schemas import (
    ComplaintCreate, ComplaintResponse, ComplaintAIResponse,
    StatusLogResponse, ComplaintFeedback as FeedbackSchema, ComplaintAppeal,
)
from ..config import settings
from ..services.ai_bridge import ai_bridge
from ..ai.priority import calculate_priority
from ..services.media_service import process_and_store_image
from ..services.complaint_access import (
    get_visible_complaint,
    serialize_public,
    serialize_owner,
    serialize_complaint,
)

CITIZEN_UPLOAD_DIR = os.path.join(
    os.path.dirname(os.path.dirname(os.path.dirname(__file__))), "uploads", "citizen"
)
os.makedirs(CITIZEN_UPLOAD_DIR, exist_ok=True)

router = APIRouter(prefix="/api/complaints", tags=["Citizens"])


def _media_url(media: Any) -> Optional[str]:
    if not media:
        return None
    if isinstance(media, str):
        if media.startswith(("http://", "https://")):
            return media
        clean = media.lstrip("/")
        if clean.startswith("api/media/"):
            return f"/{clean}"
        if clean.startswith("uploads/"):
            clean = clean[len("uploads/"):]
        return f"/api/media/{clean}"
    media_id = getattr(media, "id", None)
    if media_id:
        return f"/api/media/{media_id}"
    s3_key = getattr(media, "s3_key", None)
    if s3_key:
        clean = s3_key.lstrip("/")
        if clean.startswith("uploads/"):
            clean = clean[len("uploads/"):]
        return f"/api/media/{clean}"
    return None


def _complaint_to_response(
    c: Complaint,
    viewer_id: Optional[str] = None,
    viewer_role: Optional[str] = None,
) -> ComplaintResponse:
    """Map ORM Complaint to ComplaintResponse-compatible dict."""
    status_logs = [
        StatusLogResponse(
            id=str(t.id),
            complaint_id=str(t.complaint_id),
            from_status=t.status_from,
            to_status=t.status_to,
            remarks=t.notes,
            updated_by=str(t.changed_by) if t.changed_by else None,
            created_at=t.created_at,
        )
        for t in sorted(c.timeline or [], key=lambda x: x.created_at)
    ]
    user_dict = None
    if getattr(c, "citizen", None) and not c.is_anonymous:
        user_dict = {
            "id": str(c.citizen.id),
            "name": c.citizen.name,
            "email": c.citizen.email,
            "phone": c.citizen.phone,
        }

    inspection_images = [
        _media_url(m)
        for m in (c.media or [])
        if m.media_type == MediaType.INSPECTION_PHOTO
    ]
    resolution_images = [
        _media_url(m)
        for m in (c.media or [])
        if m.media_type == MediaType.RESOLUTION_PHOTO
    ]
    citizen_attachments = [
        _media_url(m)
        for m in (c.media or [])
        if m.media_type in (MediaType.PROOF_PHOTO, MediaType.ADDITIONAL_DOC)
    ]
    verification_images = [
        _media_url(m)
        for m in (c.media or [])
        if m.media_type == MediaType.VERIFICATION_PHOTO
    ]

    return ComplaintResponse(
        id=str(c.id),
        complaint_number=c.complaint_number,
        user_id=str(c.citizen_id),
        user=user_dict,
        title=c.title,
        category=c.category,
        subcategory=c.sub_category,
        description=c.description,
        location=c.address or (f"{c.latitude},{c.longitude}" if c.latitude else ""),
        ward=c.ward,
        latitude=c.latitude,
        longitude=c.longitude,
        is_public=c.is_public,
        priority=c.priority,
        priority_score=c.priority_score,
        urgency_score=c.urgency_score,
        ai_confidence=int(c.ai_confidence * 100) if c.ai_confidence else None,
        status=c.status,
        department_id=str(c.department_id) if c.department_id else None,
        upvotes=c.vote_count,
        comment_count=getattr(c, "comment_count", 0) or 0,
        attachments=citizen_attachments,
        citizen_evidence=citizen_attachments,
        inspection_images=inspection_images,
        resolution_proof=resolution_images,
        verification_proof=verification_images,
        resolution_remarks=c.resolution_remarks,
        citizen_rating=getattr(c, 'citizen_rating', None) if getattr(c, 'citizen_rating', None) is not None else (c.feedback[-1].rating if getattr(c, 'feedback', None) and len(c.feedback) > 0 else None),
        feedback_text=getattr(c, 'feedback_text', None) if getattr(c, 'feedback_text', None) else (c.feedback[-1].comment if getattr(c, 'feedback', None) and len(c.feedback) > 0 else None),
        created_at=c.created_at,
        updated_at=c.updated_at,
        resolved_at=c.resolved_at,
        deadline=c.sla_deadline,
        status_logs=status_logs,
        status_history=status_logs,
    )


def _complaint_to_public_response(c: Complaint) -> Dict[str, Any]:
    # Strictly zero PII: ward only, no street address, no user_id, no citizen contact info
    return serialize_public(c)


# POST /
@router.post("/", response_model=ComplaintResponse, status_code=status.HTTP_201_CREATED)
async def submit_complaint(
    request: Request,
    complaint_data: ComplaintCreate,
    background_tasks: BackgroundTasks,
    current_user: User = Depends(get_current_user),
    session: AsyncSession = Depends(get_async_session),
):
    """Submit a new complaint. Category and priority are system-assigned via AI."""
    # Optional strict security gate: require smartphone client + live GPS for citizen lodging
    if settings.ENFORCE_MOBILE_CITIZEN_LODGING and current_user.role == UserRole.CITIZEN:
        client_platform = (request.headers.get("X-Client-Platform") or "").strip().lower()
        if not client_platform.startswith(("android", "mobile", "ios")):
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail="For security and live GPS verification, new citizen grievances must be submitted from the Samadhan Setu smartphone app.",
            )
        if complaint_data.latitude is None or complaint_data.longitude is None:
            raise HTTPException(
                status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
                detail="Live GPS coordinates are required when submitting a grievance.",
            )

    complaint_repo = ComplaintRepository(session)
    dept_repo = DepartmentRepository(session)

    # L-18 FIX: Check for duplicate submission within 60s
    recent_dup = await session.execute(
        select(Complaint.id).where(
            Complaint.citizen_id == current_user.id,
            Complaint.description == complaint_data.description,
            Complaint.created_at >= datetime.now(timezone.utc) - timedelta(seconds=60),
        )
    )
    if recent_dup.scalar_one_or_none():
        raise HTTPException(
            status_code=429,
            detail="Duplicate submission detected. Please wait 60 seconds before submitting the same grievance again."
        )

    classification = await ai_bridge.classify_complaint_async(complaint_data.description)

    # M-07 FIX: Validate category against official municipal departments; fallback to AI triage
    valid_categories = {
        "Roads & Transport", "Water Supply", "Electricity",
        "Sanitation & Waste", "Health & Safety", "General"
    }
    raw_cat = (complaint_data.category or "").strip()
    category = raw_cat if raw_cat in valid_categories else classification["category"]

    # M-15 FIX: Clean and validate ward string
    clean_ward = (complaint_data.ward or "").strip() or None

    priority_result = calculate_priority(complaint_data.description, category, upvotes=0)
    priority_map = {
        "Low": ComplaintPriority.LOW,
        "Medium": ComplaintPriority.MEDIUM,
        "High": ComplaintPriority.HIGH,
        "Critical": ComplaintPriority.CRITICAL,
    }
    priority_enum = priority_map.get(priority_result["priority"], ComplaintPriority.LOW)

    department = await dept_repo.get_by_category(category)
    # C-04 FIX: If no department matches the category, route to a Central Triage
    # fallback so the complaint is never invisible to all officer queues.
    if not department:
        department = await dept_repo.get_central_triage()
    department_id = department.id if department else None
    sla_hours = await dept_repo.get_sla_hours(category, priority_result["priority"])

    complaint = await complaint_repo.create(
        citizen_id=current_user.id,
        title=complaint_data.title,
        description=complaint_data.description,
        category=category,
        address=complaint_data.location,
        ward=clean_ward,
        latitude=complaint_data.latitude,
        longitude=complaint_data.longitude,
        priority=priority_enum,
        priority_score=priority_result["score"],
        urgency_score=priority_result["breakdown"].get("urgency", 0),
        department_id=department_id,
        sla_hours=sla_hours,
        is_public=complaint_data.is_public if complaint_data.is_public is not None else True,
    )

    # Persist initial AI Triage & 6-Factor Priority breakdown into ai_results
    from app.models.orm.complaint import AIResult
    ai_record = AIResult(
        complaint_id=complaint.id,
        model_name=classification.get("model_name") or "Samadhan-Hybrid-Triage-v2",
        predicted_category=category,
        category_confidence=round(float(classification.get("confidence", 0.85)), 4),
        urgency_score=round(float(priority_result.get("breakdown", {}).get("urgency", 1.5)), 3),
        severity_score=round(float(priority_result.get("breakdown", {}).get("severity", 1.5)), 3),
        priority_score=round(float(priority_result.get("score", 1.5)), 3),
        overridden=False,
        raw_output={
            "formula": "P = 0.30*U + 0.30*S + 0.15*C + 0.10*R + 0.10*L + 0.05*H",
            "factors": priority_result.get("breakdown", {}),
            "matched_keywords": classification.get("matched_keywords", []),
        },
    )
    session.add(ai_record)
    await session.flush()

    if department_id:
        await complaint_repo.add_status_transition(
            complaint,
            ComplaintStatus.ASSIGNED,
            changed_by=current_user.id,
            actor_role=current_user.role.value,
            notes=f"Auto-assigned to {department.name} department",
        )

    # Create immediate in-app confirmation notification for the citizen
    session.add(
        Notification(
            user_id=current_user.id,
            complaint_id=complaint.id,
            type=NotificationType.STATUS_CHANGE,
            title=f"Grievance Lodged (#{complaint.complaint_number})",
            body=f"Your grievance '{complaint.title}' has been registered and assigned to {department.name if department else 'Municipal Triage'}. You will receive automatic email and app alerts at each stage.",
        )
    )

    await session.commit()

    # Automatically dispatch confirmation email in background (SMTP with safe log fallback)
    if current_user.email:
        from ..services.notification_service import notify_complaint_lodged
        background_tasks.add_task(
            notify_complaint_lodged,
            current_user.email,
            complaint.complaint_number,
            complaint.title,
        )

    # Re-fetch with ALL relations eagerly loaded (avoids MissingGreenlet on async sessions)
    loaded = await complaint_repo.get_by_id(complaint.id)
    if loaded is None:
        raise HTTPException(status_code=500, detail="Complaint saved but could not be retrieved.")

    return _complaint_to_response(loaded)


# GET /preview-ai
@router.get("/preview-ai", response_model=ComplaintAIResponse)
async def preview_ai_classification(
    description: str = Query(..., min_length=10),
    current_user: User = Depends(get_current_user),
):
    """Preview AI category + priority before submitting a complaint."""
    classification = await ai_bridge.classify_complaint_async(description)
    priority_result = calculate_priority(description, classification["category"], 0)
    return ComplaintAIResponse(
        category=classification["category"],
        priority=priority_result["priority"],
        priority_score=priority_result["score"],
        urgency_score=priority_result["breakdown"].get("urgency", 0),
        confidence=classification["confidence"],
        department_id=None,
    )


# GET /check-similar
# NOTE: MUST be declared before /{complaint_id} routes to prevent Starlette
# from matching "check-similar" as a path parameter and returning 405.
# Using GET (not POST) avoids CORS preflight (OPTIONS) which Starlette
# incorrectly 405s when a parameterised route /{complaint_id} exists below.
@router.get("/check-similar")
async def check_similar_complaints(
    description: str = Query(..., min_length=10),
    current_user: User = Depends(get_current_user),
    session: AsyncSession = Depends(get_async_session),
):
    """Return similar public complaints for the given description text."""
    repo = ComplaintRepository(session)
    recent, _ = await repo.list_complaints(is_public_only=True, limit=50, offset=0)

    similar = []
    try:
        candidates = [
            {"id": str(c.id), "text": c.description}
            for c in recent
        ]
        matches = await ai_bridge.get_similar_complaints_async(description, candidates, threshold=0.60)
        score_map = {m["complaint_id"]: m["similarity_score"] for m in matches}
        similar = [
            {
                "id": str(c.id),
                "complaint_id": str(c.id),
                "complaint_number": c.complaint_number,
                "title": c.title,
                "description": c.description,
                "similarity_score": score_map.get(str(c.id), 0.75),
                "category": c.category,
                "status": c.status.value,
                "created_at": c.created_at.isoformat() if c.created_at else None,
            }
            for c in recent
            if str(c.id) in score_map
        ]
        similar.sort(key=lambda x: x["similarity_score"], reverse=True)
    except Exception:
        similar = []

    return {
        "has_similar": len(similar) > 0,
        "similar_complaints": similar,
        "description_processed": description[:100],
    }


# GET /my
@router.get("/my", response_model=List[ComplaintResponse])
async def get_my_complaints(
    status_filter: Optional[str] = None,
    current_user: User = Depends(get_current_user),
    session: AsyncSession = Depends(get_async_session),
):
    """All complaints by the current citizen, newest first."""
    repo = ComplaintRepository(session)
    status_enum = None
    if status_filter:
        try:
            status_enum = ComplaintStatus(status_filter)
        except ValueError:
            raise HTTPException(status_code=422, detail=f"Invalid status: {status_filter}")

    complaints, _ = await repo.list_complaints(citizen_id=current_user.id, status=status_enum, limit=100)
    return [serialize_owner(c) for c in complaints]


# GET /public/feed
@router.get("/public/feed", response_model=List[ComplaintResponse])
async def get_public_complaints(
    category: Optional[str] = None,
    ward: Optional[str] = None,
    sort_by: str = Query("recent", pattern="^(recent|priority|upvotes)$"),
    page: int = Query(1, ge=1),
    per_page: int = Query(20, ge=1, le=100),
    current_user: Optional[User] = Depends(get_current_user_optional),
    session: AsyncSession = Depends(get_async_session),
):
    """Public complaint feed. Optional auth populates has_upvoted per user."""
    repo = ComplaintRepository(session)
    offset = (page - 1) * per_page
    complaints, _ = await repo.list_complaints(
        category=category,
        ward=ward,
        is_public_only=True,
        exclude_statuses=[ComplaintStatus.REJECTED],
        sort_by=sort_by,
        limit=per_page,
        offset=offset,
    )
    upvoted_ids = set()
    if current_user and complaints:
        vote_res = await session.execute(
            select(ComplaintVote.complaint_id).where(
                ComplaintVote.user_id == current_user.id,
                ComplaintVote.complaint_id.in_([c.id for c in complaints]),
            )
        )
        upvoted_ids = {row[0] for row in vote_res.all()}

    items = []
    for c in complaints:
        payload = serialize_public(c)
        payload["has_upvoted"] = c.id in upvoted_ids
        items.append(payload)
    return items


# GET /{complaint_id}
@router.get("/{complaint_id}", response_model=ComplaintResponse)
async def get_complaint(
    complaint_id: str,
    current_user: User = Depends(get_current_user),
    session: AsyncSession = Depends(get_async_session),
):
    """Complaint detail with full timeline. Access verified by get_visible_complaint and serialized without PII leaks."""
    complaint = await get_visible_complaint(complaint_id, current_user, session, allow_public=True)
    payload = await serialize_complaint(complaint, current_user, session)
    vote_res = await session.execute(
        select(ComplaintVote.id).where(
            ComplaintVote.complaint_id == complaint.id,
            ComplaintVote.user_id == current_user.id,
        )
    )
    payload["has_upvoted"] = vote_res.scalar_one_or_none() is not None
    return payload


# GET /{complaint_id}/history
@router.get("/{complaint_id}/history", response_model=List[StatusLogResponse])
async def get_complaint_history(
    complaint_id: str,
    current_user: User = Depends(get_current_user),
    session: AsyncSession = Depends(get_async_session),
):
    """Status timeline for a complaint. Actor UUIDs are redacted for citizens."""
    complaint = await get_visible_complaint(complaint_id, current_user, session, allow_public=True)
    is_staff = current_user.role in (UserRole.OFFICER, UserRole.SUPERVISOR, UserRole.ADMIN, UserRole.SUPER_ADMIN)

    return [
        StatusLogResponse(
            id=str(t.id),
            complaint_id=str(t.complaint_id),
            from_status=t.status_from,
            to_status=t.status_to,
            remarks=t.notes,
            updated_by=str(t.changed_by) if (is_staff and t.changed_by) else None,
            created_at=t.created_at,
        )
        for t in sorted(complaint.timeline or [], key=lambda x: x.created_at)
    ]


# POST /{complaint_id}/upload-images
@router.post("/{complaint_id}/upload-images")
async def upload_complaint_images(
    complaint_id: str,
    files: List[UploadFile] = File(...),
    current_user: User = Depends(get_current_user),
    session: AsyncSession = Depends(get_async_session),
):
    """Upload evidence images for a complaint. Only the complaint owner can upload."""
    try:
        cid = uuid.UUID(complaint_id)
    except ValueError:
        raise HTTPException(status_code=404, detail="Complaint not found")

    repo = ComplaintRepository(session)
    complaint = await repo.get_by_id(cid)
    if not complaint:
        raise HTTPException(status_code=404, detail="Complaint not found")
    if complaint.citizen_id != current_user.id:
        raise HTTPException(status_code=403, detail="Only the complaint owner can upload images")

    # L-03 FIX: Block evidence upload to closed or rejected complaints
    if complaint.status in (ComplaintStatus.CLOSED, ComplaintStatus.REJECTED):
        raise HTTPException(
            status_code=400,
            detail=f"Cannot upload evidence images to a {complaint.status.value} complaint.",
        )

    existing_count = len(complaint.media or [])
    if existing_count >= settings.MAX_ATTACHMENTS_PER_COMPLAINT:
        raise HTTPException(status_code=400, detail=f"Maximum {settings.MAX_ATTACHMENTS_PER_COMPLAINT} attachments allowed.")

    remaining = settings.MAX_ATTACHMENTS_PER_COMPLAINT - existing_count
    files = files[:remaining]

    uploaded, rejected = [], []
    for file in files:
        if file.content_type not in settings.ALLOWED_IMAGE_TYPES:
            rejected.append({"filename": file.filename, "reason": "Unsupported file type"})
            continue

        # BUG-07 FIX: Route ALL citizen uploads through process_and_store_image so
        # that EXIF metadata is stripped, perceptual hash is computed, and dedup
        # is applied — previously was writing raw bytes directly to disk.
        # M-03 FIX: Capture extracted EXIF metadata before stripping
        try:
            s3_key, file_url, file_size, exif_meta = await process_and_store_image(
                file=file,
                complaint_id=complaint.id,
                media_type=MediaType.PROOF_PHOTO,
            )
        except Exception as exc:
            rejected.append({"filename": file.filename, "reason": str(exc)})
            continue

        media_row = await repo.add_media_proof(
            complaint_id=complaint.id,
            media_type=MediaType.PROOF_PHOTO,
            s3_key=s3_key,
            file_name=os.path.basename(s3_key),
            file_size_bytes=file_size,
            mime_type=file.content_type or "image/jpeg",
            latitude=exif_meta.get("latitude") if exif_meta else None,
            longitude=exif_meta.get("longitude") if exif_meta else None,
            captured_at=exif_meta.get("captured_at") if exif_meta else None,
            device_info=exif_meta.get("device_info") if exif_meta else None,
            uploaded_by=current_user.id,
        )
        from app.services.storage import storage as _storage
        from app.services.ai_bridge import upsert_yolo_media_analysis
        local_path = _storage.get_file_path(s3_key)
        if local_path:
            yolo_res = await ai_bridge.analyze_image_async(local_path, complaint.category)
            await upsert_yolo_media_analysis(session, complaint, media_row.id, yolo_res)
        uploaded.append(file_url)

    await session.commit()
    return {
        "message": f"Uploaded {len(uploaded)} image(s).",
        "uploaded": uploaded,
        "rejected": rejected,
    }


# POST /{complaint_id}/upvote
@router.post("/{complaint_id}/upvote")
async def upvote_complaint(
    complaint_id: str,
    current_user: User = Depends(get_current_user),
    session: AsyncSession = Depends(get_async_session),
):
    """Upvote a public complaint. One vote per user per complaint."""
    try:
        cid = uuid.UUID(complaint_id)
    except ValueError:
        raise HTTPException(status_code=404, detail="Complaint not found")

    repo = ComplaintRepository(session)
    complaint = await repo.get_by_id(cid)
    if not complaint:
        raise HTTPException(status_code=404, detail="Complaint not found")
    if not complaint.is_public:
        raise HTTPException(status_code=404, detail="Complaint not public")

    # M3 fix: Prevent self-voting
    if complaint.citizen_id == current_user.id:
        raise HTTPException(status_code=400, detail="Citizens cannot upvote their own grievances")

    voted, new_votes = await repo.upvote(complaint.id, current_user.id, VoteType.UPVOTE)
    await session.commit()

    if not voted:
        # Vote was removed (toggled off)
        return {"message": "Vote removed", "upvotes": new_votes, "has_upvoted": False}

    # H-08 FIX: Only recompute priority at vote milestones if no Nodal Officer
    # has manually overridden the AI triage. When AIResult.overridden is True,
    # vote-based priority recalculation must be skipped.
    if new_votes in (5, 10, 25, 50, 100):
        ai_results = getattr(complaint, "ai_results", None)
        human_overridden = ai_results and any(getattr(r, "overridden", False) for r in ai_results)
        if not human_overridden:
            priority_res = calculate_priority(
                complaint.description,
                complaint.category,
                upvotes=new_votes,
            )
            complaint.priority_score = priority_res["score"]
            complaint.priority = ComplaintPriority(priority_res["priority"].lower())
        await session.commit()

    return {"message": "Upvoted successfully", "upvotes": new_votes, "has_upvoted": True}


class CommentCreatePayload(BaseModel):
    body: str = Field(..., min_length=1, max_length=1000)


# GET /{complaint_id}/comments
@router.get("/{complaint_id}/comments")
async def get_complaint_comments(
    complaint_id: str,
    page: int = Query(1, ge=1),
    page_size: int = Query(50, ge=1, le=100),
    current_user: Optional[User] = Depends(get_current_user_optional),
    session: AsyncSession = Depends(get_async_session),
):
    """List public comments for a visible complaint."""
    complaint = await get_visible_complaint(
        complaint_id, current_user, session, allow_public=True, lightweight=True
    )

    offset = (page - 1) * page_size
    result = await session.execute(
        select(ComplaintComment, User.name, User.role)
        .join(User, ComplaintComment.user_id == User.id)
        .where(ComplaintComment.complaint_id == complaint.id)
        .order_by(ComplaintComment.created_at.asc())
        .offset(offset)
        .limit(page_size)
    )
    rows = result.all()

    total_res = await session.execute(
        select(func.count(ComplaintComment.id)).where(
            ComplaintComment.complaint_id == complaint.id
        )
    )
    total = total_res.scalar_one() or 0

    is_admin = bool(
        current_user and current_user.role in (UserRole.ADMIN, UserRole.SUPER_ADMIN)
    )

    comments = []
    for row in rows:
        cm = row.ComplaintComment
        role_val = row.role.value if hasattr(row.role, "value") else str(row.role)
        is_owner = bool(current_user and cm.user_id == current_user.id)
        comments.append({
            "id": str(cm.id),
            "complaint_id": str(cm.complaint_id),
            "user_name": row.name or "Citizen",
            "user_role": role_val,
            "body": cm.body,
            "is_owner": is_owner,
            "can_delete": is_owner or is_admin,
            "created_at": cm.created_at.isoformat() if cm.created_at else None,
        })

    return {
        "comments": comments,
        "total": total,
        "page": page,
        "page_size": page_size,
    }


# POST /{complaint_id}/comments
@router.post("/{complaint_id}/comments", status_code=201)
async def add_complaint_comment(
    complaint_id: str,
    payload: CommentCreatePayload,
    current_user: User = Depends(get_current_user),
    session: AsyncSession = Depends(get_async_session),
):
    """Add a community comment on a visible public grievance."""
    complaint = await get_visible_complaint(
        complaint_id, current_user, session, allow_public=True, lightweight=True
    )
    cleaned = payload.body.strip()
    if not cleaned:
        raise HTTPException(status_code=422, detail="Comment cannot be empty")

    comment = ComplaintComment(
        id=uuid.uuid4(),
        complaint_id=complaint.id,
        user_id=current_user.id,
        body=cleaned,
    )
    session.add(comment)
    res = await session.execute(
        update(Complaint)
        .where(Complaint.id == complaint.id)
        .values(comment_count=Complaint.comment_count + 1)
        .returning(Complaint.comment_count)
    )
    new_count = res.scalar_one()
    await session.commit()
    await session.refresh(comment)

    role_val = current_user.role.value if hasattr(current_user.role, "value") else str(current_user.role)
    return {
        "id": str(comment.id),
        "complaint_id": str(comment.complaint_id),
        "user_name": current_user.name or "Citizen",
        "user_role": role_val,
        "body": comment.body,
        "is_owner": True,
        "can_delete": True,
        "comment_count": new_count,
        "created_at": comment.created_at.isoformat() if comment.created_at else None,
    }


# DELETE /{complaint_id}/comments/{comment_id}
@router.delete("/{complaint_id}/comments/{comment_id}")
async def delete_complaint_comment(
    complaint_id: str,
    comment_id: str,
    current_user: User = Depends(get_current_user),
    session: AsyncSession = Depends(get_async_session),
):
    """Delete own comment (or admin moderation delete)."""
    try:
        cid = uuid.UUID(complaint_id)
        cmid = uuid.UUID(comment_id)
    except ValueError:
        raise HTTPException(status_code=404, detail="Comment not found")

    comment = await session.get(ComplaintComment, cmid)
    if not comment or comment.complaint_id != cid:
        raise HTTPException(status_code=404, detail="Comment not found")

    is_admin = current_user.role in (UserRole.ADMIN, UserRole.SUPER_ADMIN)
    if comment.user_id != current_user.id and not is_admin:
        raise HTTPException(status_code=403, detail="Cannot delete another user's comment")

    await session.delete(comment)
    res = await session.execute(
        update(Complaint)
        .where(Complaint.id == cid)
        .values(comment_count=func.greatest(Complaint.comment_count - 1, 0))
        .returning(Complaint.comment_count)
    )
    new_count = res.scalar_one_or_none() or 0
    await session.commit()
    return {"deleted": True, "comment_count": new_count}


# POST /{complaint_id}/feedback
@router.post("/{complaint_id}/feedback")
async def submit_feedback(
    complaint_id: str,
    payload: FeedbackSchema,
    user: User = Depends(get_current_user),
    session: AsyncSession = Depends(get_db_session),
):
    """
    Samadhan Setu Citizen Resolution Gate:
    - If satisfied=True (default when rating >= 3): stores rating/comment and closes complaint.
    - If satisfied=False: redirects citizen to Appeal Level 1 flow.
    M-17 FIX: Uses typed FeedbackSchema Pydantic model.
    """
    repo = ComplaintRepository(session)
    try:
        cid = uuid.UUID(complaint_id)
    except ValueError:
        raise HTTPException(status_code=400, detail="Invalid complaint ID")

    complaint = await repo.get_by_id(cid)
    if not complaint:
        raise HTTPException(status_code=404, detail="Complaint not found")

    user_id_str = str(user.id) if hasattr(user, "id") else str(user.get("id"))

    if str(complaint.citizen_id) != user_id_str:
        raise HTTPException(status_code=403, detail="Only the complainant can submit resolution feedback")

    status_val = complaint.status.value if hasattr(complaint.status, "value") else str(complaint.status)
    if status_val not in ("resolved", "closed"):
        raise HTTPException(status_code=400, detail="Feedback can only be submitted after resolution (ATR)")

    rating = payload.rating
    comment = (payload.feedback_text or payload.comment or "").strip()
    satisfied = payload.satisfied if payload.satisfied is not None else (rating >= 3)

    # Save on both Complaint columns (added in migration a1b2c3d4e5f6) and CitizenFeedback table
    complaint.citizen_rating = rating
    complaint.feedback_text = comment

    existing_fb = (
        await session.execute(
            select(CitizenFeedback).where(
                CitizenFeedback.complaint_id == cid,
                CitizenFeedback.citizen_id == uuid.UUID(user_id_str),
            )
        )
    ).scalar_one_or_none()

    if existing_fb:
        existing_fb.rating = rating
        existing_fb.comment = comment
    else:
        session.add(
            CitizenFeedback(
                complaint_id=cid,
                citizen_id=uuid.UUID(user_id_str),
                rating=rating,
                comment=comment,
            )
        )

    if satisfied and status_val == "resolved":
        await repo.add_status_transition(
            complaint_id=cid,
            from_status=complaint.status,
            to_status=ComplaintStatus.CLOSED,
            actor_id=uuid.UUID(user_id_str),
            actor_role="citizen",
            notes=f"Citizen verified ATR & closed complaint (Rating: {rating}/5). {comment}",
        )
    elif not satisfied:
        curr_level = complaint.appeal_level or 0
        if curr_level >= 2:
            raise HTTPException(
                status_code=400,
                detail="Maximum appeal level (Level 2) reached. No further appeals permitted."
            )
        next_level = curr_level + 1
        complaint.appeal_level = next_level
        target_status = ComplaintStatus.APPEALED_L2 if next_level == 2 else ComplaintStatus.APPEALED_L1

        await repo.add_status_transition(
            complaint_id=cid,
            from_status=complaint.status,
            to_status=target_status,
            actor_id=uuid.UUID(user_id_str),
            actor_role="citizen",
            notes=f"Appeal Level {next_level} triggered (Citizen unsatisfied with ATR, Rating: {rating}/5): {comment}",
            appeal_level=next_level,
        )
        # H-01 FIX: Never erase historical breach data on appeal.
        # Preserve the original sla_breached flag for audit/compliance.
        # Only set a fresh appeal SLA deadline without clearing the breach flag.
        prev_deadline = complaint.sla_deadline
        sla_hours = 48 if next_level == 1 else 24
        complaint.sla_deadline = datetime.now(timezone.utc) + timedelta(hours=sla_hours)

        # Record immutable SLA event (H-01 FIX)
        await repo.record_sla_event(
            complaint_id=cid,
            event_type=f"appeal_level_{next_level}",
            sla_hours=sla_hours,
            previous_deadline=prev_deadline,
            new_deadline=complaint.sla_deadline,
            actor_id=uuid.UUID(user_id_str),
            actor_role="citizen",
            notes=f"Appeal Level {next_level} triggered: {comment}",
        )

    await session.commit()
    updated = await repo.get_by_id(cid)
    return {
        "message": "Complaint closed with citizen satisfaction" if satisfied else f"Appeal Level {next_level} registered",
        "complaint": serialize_owner(updated),
    }


@router.post("/{complaint_id}/appeal")
async def file_citizen_appeal(
    complaint_id: str,
    payload: ComplaintAppeal,
    user: User = Depends(get_current_user),
    session: AsyncSession = Depends(get_db_session),
):
    """
    Explicit Samadhan Setu Multi-Tier Appeal Protocol:
    - Level 1: Nodal Appellate Authority (APPEALED_L1)
    - Level 2: Sub / Appellate Authority (APPEALED_L2)
    Appeals are strictly restricted to resolved, closed, or rejected complaints.
    M-17 FIX: Uses typed ComplaintAppeal Pydantic model.
    """
    repo = ComplaintRepository(session)
    try:
        cid = uuid.UUID(complaint_id)
    except ValueError:
        raise HTTPException(status_code=400, detail="Invalid complaint ID")

    complaint = await repo.get_by_id(cid)
    if not complaint:
        raise HTTPException(status_code=404, detail="Complaint not found")

    user_id_str = str(user.id) if hasattr(user, "id") else str(user.get("id"))

    if str(complaint.citizen_id) != user_id_str:
        raise HTTPException(status_code=403, detail="Only the filing citizen can lodge an appeal")

    # Enforce allowed statuses for appeal: only from RESOLVED, CLOSED, or REJECTED.
    # An active appeal (APPEALED_L1 or APPEALED_L2) must be adjudicated before filing a subsequent appeal.
    valid_appeal_statuses = (
        ComplaintStatus.RESOLVED,
        ComplaintStatus.CLOSED,
        ComplaintStatus.REJECTED,
    )
    if complaint.status not in valid_appeal_statuses:
        raise HTTPException(
            status_code=400,
            detail=f"Cannot appeal a complaint in '{complaint.status.value}' status. Active appeals must be adjudicated by appellate authorities before filing a subsequent appeal."
        )

    curr_level = complaint.appeal_level or 0
    if curr_level >= 2:
        raise HTTPException(
            status_code=400,
            detail="Maximum appeal level (Level 2) reached. No further appeals permitted."
        )

    reason = payload.reason.strip()

    next_level = curr_level + 1
    authority_name = "Appellate Authority (Level 2)" if next_level == 2 else "Nodal Authority (Level 1)"
    target_status = ComplaintStatus.APPEALED_L2 if next_level == 2 else ComplaintStatus.APPEALED_L1

    complaint.appeal_level = next_level
    complaint.appeal_remarks = reason
    # H-01 FIX: Never erase historical breach data on appeal.
    # Preserve the original sla_breached flag — only set a fresh appeal SLA deadline.
    prev_deadline = complaint.sla_deadline
    sla_hours = 48 if next_level == 1 else 24
    complaint.sla_deadline = datetime.now(timezone.utc) + timedelta(hours=sla_hours)

    await repo.add_status_transition(
        complaint_id=cid,
        from_status=complaint.status,
        to_status=target_status,
        actor_id=uuid.UUID(user_id_str),
        actor_role="citizen",
        notes=f"[APPEAL LEVEL {next_level} -> {authority_name}] Citizen Appeal Reason: {reason}",
        appeal_level=next_level,
        appeal_remarks=reason,
    )

    # Record immutable SLA transition in audit ledger (H-01 FIX)
    await repo.record_sla_event(
        complaint_id=cid,
        event_type=f"appeal_level_{next_level}",
        sla_hours=sla_hours,
        previous_deadline=prev_deadline,
        new_deadline=complaint.sla_deadline,
        actor_id=uuid.UUID(user_id_str),
        actor_role="citizen",
        notes=f"Appeal Level {next_level} filed with {authority_name}: {reason}",
    )

    await session.commit()
    updated = await repo.get_by_id(cid)
    return {
        "message": f"Appeal Level {next_level} filed with {authority_name}",
        "appeal_level": next_level,
        "authority": authority_name,
        "complaint": serialize_owner(updated),
    }


# POST /verify-priority
@router.post("/verify-priority")
async def verify_priority(
    urgency: int = Query(..., ge=0, le=10),
    severity: int = Query(..., ge=0, le=10),
    upvotes: int = Query(0, ge=0),
    category: str = Query("General"),
    current_user: User = Depends(get_current_user),
):
    """Verify priority score and SLA tier aligned with canonical calculate_priority engine (L12 fix)."""
    norm_severity = 1.0 + (severity / 10.0) * 2.0
    res = calculate_priority(
        text="",
        category=category,
        upvotes=upvotes,
        ai_urgency_score=urgency,
        fused_severity=int(round(norm_severity)),
    )

    return {
        "priority": res["priority"].upper(),
        "priority_score": res["score"],
        "sla_target_hours": res["sla_hours"],
        "breakdown": res["breakdown"],
    }


# ── DPDP Act 2023 Compliance Endpoints (H-12 / L-11 FIX) ────────────────────
@router.get("/dpdp/export")
async def dpdp_export_citizen_data(
    current_user: User = Depends(get_current_user),
    session: AsyncSession = Depends(get_db_session),
):
    """
    India Digital Personal Data Protection (DPDP) Act 2023 - Section 11 Compliance:
    Right to access and export personal data in a structured, machine-readable format.
    """
    repo = ComplaintRepository(session)
    user_complaints = await repo.get_by_citizen(citizen_id=current_user.id, limit=500, offset=0)

    complaints_data = []
    for c in user_complaints:
        complaints_data.append({
            "id": str(c.id),
            "complaint_number": c.complaint_number,
            "title": c.title,
            "description": c.description,
            "category": c.category,
            "status": c.status.value if hasattr(c.status, "value") else str(c.status),
            "priority": c.priority.value if hasattr(c.priority, "value") else str(c.priority),
            "address": c.address,
            "ward": c.ward,
            "city": c.city,
            "created_at": c.created_at.isoformat() if c.created_at else None,
            "resolved_at": c.resolved_at.isoformat() if c.resolved_at else None,
            "sla_deadline": c.sla_deadline.isoformat() if c.sla_deadline else None,
            "sla_breached": c.sla_breached,
            "feedback": [
                {"rating": f.rating, "comment": f.comment, "created_at": f.created_at.isoformat()}
                for f in (c.feedback or [])
            ],
            "timeline": [
                {"from_status": t.status_from, "to_status": t.status_to, "notes": t.notes, "time": t.created_at.isoformat()}
                for t in (c.timeline or [])
            ],
        })

    return {
        "dpdp_version": "DPDP Act 2023 Section 11",
        "exported_at": datetime.now(timezone.utc).isoformat(),
        "data_principal": {
            "id": str(current_user.id),
            "full_name": current_user.name,
            "email": current_user.email,
            "phone": current_user.phone,
            "role": current_user.role.value if hasattr(current_user.role, "value") else str(current_user.role),
            "created_at": current_user.created_at.isoformat() if current_user.created_at else None,
        },
        "complaints_count": len(complaints_data),
        "complaints": complaints_data,
    }


@router.post("/dpdp/erasure-request")
async def dpdp_request_data_erasure(
    payload: dict,
    current_user: User = Depends(get_current_user),
    session: AsyncSession = Depends(get_db_session),
):
    """
    India DPDP Act 2023 - Section 12 Compliance:
    Right to erasure / correction. Redacts citizen PII from historical closed grievances
    while maintaining immutable municipal audit logs.
    """
    reason = (payload.get("reason") or "Right to erasure exercised under DPDP Act 2023").strip()

    # Log erasure request into tamper-evident audit ledger
    session.add(
        AuditLog(
            action="DPDP_DATA_ERASURE_REQUEST",
            entity_type="user",
            entity_id=str(current_user.id),
            actor_id=current_user.id,
            actor_role="citizen",
            details={
                "reason": reason,
                "requested_at": datetime.now(timezone.utc).isoformat(),
                "compliance": "DPDP Act 2023 Section 12",
            },
        )
    )
    await session.commit()

    return {
        "status": "acknowledged",
        "message": "DPDP erasure request logged and queued for administrative compliance review.",
        "compliance_reference": f"DPDP-{datetime.now(timezone.utc).year}-{str(current_user.id)[:8].upper()}",
    }
