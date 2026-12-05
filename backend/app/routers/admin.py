"""
Admin Router — PostgreSQL edition.
System administration: stats, departments, officers, users, category mappings, SLA rules, audit logs.
"""
import uuid
from typing import List, Optional, Union

from fastapi import APIRouter, Depends, HTTPException, Query
from pydantic import BaseModel, Field
from sqlalchemy import select, func, update
from sqlalchemy.ext.asyncio import AsyncSession
from sqlalchemy.orm import selectinload

from ..db.session import get_async_session
from ..auth import get_current_user, require_admin, require_officer, hash_password_async
from ..models.orm import User, Complaint, Department, CategoryMapping, Officer
from ..models.orm.department import SLARule
from ..models.orm.team import Team
from ..models.orm.enums import ComplaintStatus, UserRole
from ..repositories.user_repo import UserRepository
from ..repositories.department_repo import DepartmentRepository
from ..schemas import (
    UserResponse, ComplaintStats,
    DepartmentCreate, DepartmentUpdate, DepartmentResponse,
    CategoryMappingCreate, CategoryMappingResponse,
    SLARuleCreate, SLARuleResponse,
    OfficerCreate, OfficerResponse,
)

router = APIRouter(prefix="/api/admin", tags=["Admin"])


# ──────────────────────────────────────────────────────────────────────────────
# Helpers
# ──────────────────────────────────────────────────────────────────────────────

def _dept_to_response(d: Department) -> DepartmentResponse:
    return DepartmentResponse(
        id=str(d.id),
        name=d.name,
        code=d.code,
        description=d.description,
        contact_email=d.contact_email,
        contact_phone=d.contact_phone,
        is_active=d.is_active,
        keywords=[],
        created_at=d.created_at,
    )


def _user_to_response(u: User) -> UserResponse:
    return UserResponse(
        id=str(u.id),
        email=u.email,
        name=u.name,
        phone=u.phone,
        role=u.role,
        created_at=u.created_at,
    )


def _officer_to_response(o: Officer) -> OfficerResponse:
    return OfficerResponse(
        id=str(o.id),
        user_id=str(o.user_id),
        email=o.user.email if o.user else "",
        name=o.user.name if o.user else "",
        phone=o.user.phone if o.user else None,
        department_id=str(o.department_id),
        department_name=o.department.name if o.department else None,
        employee_id=o.employee_id,
        designation=o.designation,
        is_active=o.is_active,
        total_resolved=o.total_resolved,
        avg_resolution_hours=o.avg_resolution_hours,
        rating=o.rating,
        created_at=o.created_at,
    )


# ──────────────────────────────────────────────────────────────────────────────
# Dashboard stats
# ──────────────────────────────────────────────────────────────────────────────

@router.get("/stats", response_model=ComplaintStats)
async def get_dashboard_stats(
    current_user: User = Depends(require_admin),
    session: AsyncSession = Depends(get_async_session),
):
    """Comprehensive complaint statistics for admin dashboard."""
    total_res = await session.execute(select(func.count(Complaint.id)))
    total = total_res.scalar() or 0

    counts = {}
    for s in ComplaintStatus:
        res = await session.execute(select(func.count()).where(Complaint.status == s))
        counts[s.value] = res.scalar() or 0

    # Category breakdown
    cat_res = await session.execute(
        select(Complaint.category, func.count().label("n"))
        .group_by(Complaint.category)
        .order_by(func.count().desc())
    )
    by_category = {row.category: row.n for row in cat_res}

    # Priority breakdown
    pri_res = await session.execute(
        select(Complaint.priority, func.count().label("n"))
        .group_by(Complaint.priority)
    )
    by_priority = {}
    for row in pri_res:
        val = row.priority.value if hasattr(row.priority, "value") else str(row.priority)
        by_priority[val.lower()] = row.n
        by_priority[val.capitalize()] = row.n

    # BUG-13: Live appealed count instead of hardcoded 0
    appealed_res = await session.execute(
        select(func.count()).where(
            Complaint.status.in_([
                ComplaintStatus.APPEALED,
                ComplaintStatus.APPEALED_L1,
                ComplaintStatus.APPEALED_L2,
            ])
        )
    )
    appealed_count = appealed_res.scalar() or 0

    return ComplaintStats(
        total=total,
        submitted=counts.get("submitted", 0),
        verified=counts.get("verified", 0),
        assigned=counts.get("assigned", 0),
        in_progress=counts.get("in_progress", 0),
        resolved=counts.get("resolved", 0),
        closed=counts.get("closed", 0),
        reopened=counts.get("reopened", 0),
        appealed=appealed_count,
        by_category=by_category,
        by_priority=by_priority,
    )


@router.get("/stats/summary")
async def get_stats_summary(
    current_user: User = Depends(require_admin),
    session: AsyncSession = Depends(get_async_session),
):
    """High-level summary metrics used by admin dashboard cards."""
    total_res = await session.execute(select(func.count(Complaint.id)))
    total = total_res.scalar() or 0

    resolved_res = await session.execute(
        select(func.count()).where(Complaint.status == ComplaintStatus.RESOLVED)
    )
    resolved = resolved_res.scalar() or 0

    closed_res = await session.execute(
        select(func.count()).where(Complaint.status == ComplaintStatus.CLOSED)
    )
    closed = closed_res.scalar() or 0

    # M-13 FIX: Accurately count all non-terminal complaints (includes escalated, reopened, appealed)
    active_res = await session.execute(
        select(func.count()).where(
            Complaint.status.not_in([
                ComplaintStatus.RESOLVED,
                ComplaintStatus.CLOSED,
                ComplaintStatus.REJECTED,
            ])
        )
    )
    active = active_res.scalar() or 0

    total_resolved_closed = resolved + closed
    resolution_rate = round((total_resolved_closed / total * 100) if total else 0)

    # Task counts from assignments table
    try:
        from ..models.orm.team import TaskAssignment
        tasks_total_res = await session.execute(select(func.count(TaskAssignment.id)))
        tasks_total = tasks_total_res.scalar() or 0
        tasks_done_res = await session.execute(
            select(func.count(TaskAssignment.id)).where(TaskAssignment.completed_at.is_not(None))
        )
        tasks_done = tasks_done_res.scalar() or 0
    except Exception:
        tasks_total = 0
        tasks_done = 0

    return {
        "total_complaints": total,
        "active_complaints": active,
        "resolved_complaints": total_resolved_closed,
        "resolution_rate": resolution_rate,
        "total_tasks": tasks_total,
        "tasks_completed": tasks_done,
    }


# ──────────────────────────────────────────────────────────────────────────────
# Complaints (admin view — all complaints)
# ──────────────────────────────────────────────────────────────────────────────

@router.get("/complaints")
async def list_all_complaints(
    status_filter: Optional[str] = None,
    category: Optional[str] = None,
    page: int = Query(1, ge=1),
    per_page: int = Query(50, ge=1, le=200),
    current_user: User = Depends(require_admin),
    session: AsyncSession = Depends(get_async_session),
):
    """List all complaints system-wide. Admin only."""
    from ..models.orm.enums import MediaType
    query = select(Complaint).options(selectinload(Complaint.media)).order_by(Complaint.created_at.desc())

    if status_filter:
        try:
            s_enum = ComplaintStatus(status_filter.lower())
            query = query.where(Complaint.status == s_enum)
        except ValueError:
            raise HTTPException(status_code=422, detail=f"Invalid status: {status_filter}")

    if category:
        query = query.where(Complaint.category.ilike(f"%{category}%"))

    count_q = select(func.count()).select_from(query.subquery())
    total_res = await session.execute(count_q)
    total = total_res.scalar() or 0

    offset = (page - 1) * per_page
    query = query.limit(per_page).offset(offset)
    res = await session.execute(query)
    complaints = res.scalars().all()

    return {
        "total": total,
        "page": page,
        "per_page": per_page,
        "complaints": [
            {
                "id": str(c.id),
                "complaint_number": c.complaint_number,
                "title": c.title,
                "category": c.category,
                "status": c.status.value,
                "priority": c.priority.value,
                "location": c.address or "",
                "address": c.address or "",
                "ward": c.ward,
                "user_id": str(c.citizen_id),
                "citizen_id": str(c.citizen_id),
                "department_id": str(c.department_id) if c.department_id else None,
                "attachments": [
                    f"/api/media/{m.id}"
                    for m in (c.media or [])
                    if m.media_type in (MediaType.PROOF_PHOTO, MediaType.ADDITIONAL_DOC)
                ],
                "inspection_images": [
                    f"/api/media/{m.id}"
                    for m in (c.media or [])
                    if m.media_type == MediaType.INSPECTION_PHOTO
                ],
                "resolution_proof": [
                    f"/api/media/{m.id}"
                    for m in (c.media or [])
                    if m.media_type == MediaType.RESOLUTION_PHOTO
                ],
                "verification_proof": [
                    f"/api/media/{m.id}"
                    for m in (c.media or [])
                    if m.media_type == MediaType.VERIFICATION_PHOTO
                ],
                "created_at": c.created_at.isoformat() if c.created_at else None,
                "updated_at": c.updated_at.isoformat() if c.updated_at else (c.created_at.isoformat() if c.created_at else None),
            }
            for c in complaints
        ],
    }


# ──────────────────────────────────────────────────────────────────────────────
# Tasks (admin view — all tasks)
# ──────────────────────────────────────────────────────────────────────────────

@router.get("/tasks")
async def list_all_tasks(
    status_filter: Optional[str] = None,
    department_id: Optional[str] = None,
    page: int = Query(1, ge=1),
    per_page: int = Query(50, ge=1, le=200),
    current_user: User = Depends(require_admin),
    session: AsyncSession = Depends(get_async_session),
):
    """List all tasks/assignments system-wide. Admin only."""
    try:
        from ..models.orm.team import TaskAssignment, Team
    except ImportError:
        return {"total": 0, "page": page, "per_page": per_page, "tasks": []}

    query = (
        select(TaskAssignment)
        .options(
            selectinload(TaskAssignment.complaint),
            selectinload(TaskAssignment.team).selectinload(Team.department)
        )
        .order_by(TaskAssignment.assigned_at.desc())
    )

    if status_filter:
        if status_filter.lower() == "completed":
            query = query.where(TaskAssignment.completed_at.is_not(None))
        elif status_filter.lower() in ("active", "assigned", "in_progress", "pending"):
            query = query.where(TaskAssignment.is_active.is_(True))
    if department_id:
        try:
            dept_uuid = uuid.UUID(department_id)
            query = query.join(TaskAssignment.team).where(Team.department_id == dept_uuid)
        except ValueError:
            raise HTTPException(status_code=422, detail="Invalid department_id UUID")

    count_q = select(func.count()).select_from(query.subquery())
    total_res = await session.execute(count_q)
    total = total_res.scalar() or 0

    offset = (page - 1) * per_page
    query = query.limit(per_page).offset(offset)
    res = await session.execute(query)
    tasks = res.scalars().all()

    return {
        "total": total,
        "page": page,
        "per_page": per_page,
        "tasks": [
            {
                "id": str(t.id),
                "complaint_id": str(t.complaint_id),
                "department_id": str(t.team.department_id) if t.team else None,
                "department_name": t.team.department.name if t.team and t.team.department else None,
                "team_name": t.team.name if t.team else None,
                "status": "completed" if t.completed_at else ("active" if t.is_active else "inactive"),
                "notes": t.reason or "",
                "created_at": t.assigned_at.isoformat() if t.assigned_at else None,
                "updated_at": t.completed_at.isoformat() if t.completed_at else (t.assigned_at.isoformat() if t.assigned_at else None),
            }
            for t in tasks
        ],
    }


# ──────────────────────────────────────────────────────────────────────────────
# Audit Logs
# ──────────────────────────────────────────────────────────────────────────────

@router.get("/audit-logs")
async def list_audit_logs(
    entity_type: Optional[str] = None,
    entity_id: Optional[str] = None,
    action: Optional[str] = None,
    limit: int = Query(100, ge=1, le=500),
    current_user: User = Depends(require_admin),
    session: AsyncSession = Depends(get_async_session),
):
    """List audit log entries. Admin only."""
    try:
        from ..models.orm.audit import AuditLog
    except ImportError:
        return []

    query = select(AuditLog).order_by(AuditLog.created_at.desc()).limit(limit)

    if entity_type:
        query = query.where(AuditLog.entity_type == entity_type)
    if entity_id:
        query = query.where(AuditLog.entity_id == entity_id)
    if action:
        query = query.where(AuditLog.action == action)

    res = await session.execute(query)
    logs = res.scalars().all()

    return [
        {
            "id": str(log.id),
            "action": log.action,
            "entity_type": log.entity_type,
            "entity_id": str(log.entity_id),
            "actor_id": str(log.actor_id) if log.actor_id else None,
            "actor_role": log.actor_role,
            "details": log.details,
            "created_at": log.created_at.isoformat(),
        }
        for log in logs
    ]


# ──────────────────────────────────────────────────────────────────────────────
# Officer management (full CRUD)
# ──────────────────────────────────────────────────────────────────────────────

@router.get("/officers", response_model=List[OfficerResponse])
async def list_officers(
    department_id: Optional[str] = None,
    active_only: bool = Query(False),
    page: int = Query(1, ge=1),
    per_page: int = Query(50, ge=1, le=200),
    current_user: User = Depends(require_admin),
    session: AsyncSession = Depends(get_async_session),
):
    """List all officers with optional department filter."""
    query = (
        select(Officer)
        .options(selectinload(Officer.user), selectinload(Officer.department))
        .order_by(Officer.created_at.desc())
    )

    if active_only:
        query = query.where(Officer.is_active.is_(True))
    if department_id:
        try:
            dept_uuid = uuid.UUID(department_id)
            query = query.where(Officer.department_id == dept_uuid)
        except ValueError:
            raise HTTPException(status_code=422, detail="Invalid department_id UUID")

    offset = (page - 1) * per_page
    query = query.limit(per_page).offset(offset)
    res = await session.execute(query)
    officers = res.scalars().all()
    return [_officer_to_response(o) for o in officers]


@router.post("/officers", response_model=OfficerResponse, status_code=201)
async def create_officer(
    officer_data: OfficerCreate,
    current_user: User = Depends(require_admin),
    session: AsyncSession = Depends(get_async_session),
):
    """Create a new officer account. Creates both the User and Officer profile."""
    # Validate department
    try:
        dept_uuid = uuid.UUID(officer_data.department_id)
    except ValueError:
        raise HTTPException(status_code=422, detail="Invalid department_id UUID")

    dept_res = await session.execute(select(Department).where(Department.id == dept_uuid))
    dept = dept_res.scalar_one_or_none()
    if not dept:
        raise HTTPException(status_code=404, detail="Department not found")

    # Check email uniqueness (M-12 fix: 409)
    email_clean = officer_data.email.strip().lower()
    email_res = await session.execute(select(User).where(User.email == email_clean))
    if email_res.scalar_one_or_none():
        raise HTTPException(status_code=409, detail="Email already registered")

    # Check employee_id uniqueness (M-12 fix: 409)
    emp_clean = officer_data.employee_id.strip()
    emp_res = await session.execute(
        select(Officer).where(Officer.employee_id == emp_clean)
    )
    if emp_res.scalar_one_or_none():
        raise HTTPException(status_code=409, detail="Employee ID already in use")

    phone_clean = officer_data.phone.strip() if officer_data.phone and officer_data.phone.strip() else None
    if phone_clean:
        phone_res = await session.execute(select(User).where(User.phone == phone_clean))
        if phone_res.scalar_one_or_none():
            raise HTTPException(status_code=400, detail="Phone number already registered to another user")

    # Create user
    new_user = User(
        id=uuid.uuid4(),
        email=email_clean,
        name=officer_data.name.strip(),
        phone=phone_clean,
        password_hash=await hash_password_async(officer_data.password),  # BUG-11
        role=UserRole.OFFICER,
    )
    session.add(new_user)
    await session.flush()  # get new_user.id without committing

    # Create officer profile
    new_officer = Officer(
        id=uuid.uuid4(),
        user_id=new_user.id,
        department_id=dept_uuid,
        employee_id=emp_clean,
        designation=officer_data.designation.strip() if officer_data.designation else None,
        jurisdiction_wards=officer_data.jurisdiction_wards,
    )
    session.add(new_officer)
    await session.commit()

    # Re-fetch with relationships
    officer_res = await session.execute(
        select(Officer)
        .options(selectinload(Officer.user), selectinload(Officer.department))
        .where(Officer.id == new_officer.id)
    )
    officer = officer_res.scalar_one_or_none()
    if not officer:
        raise HTTPException(status_code=404, detail="Officer record not found")
    return _officer_to_response(officer)


@router.put("/officers/{officer_id}", response_model=OfficerResponse)
async def update_officer(
    officer_id: str,
    department_id: Optional[str] = None,
    designation: Optional[str] = None,
    is_active: Optional[bool] = None,
    current_user: User = Depends(require_admin),
    session: AsyncSession = Depends(get_async_session),
):
    """Update an officer's department, designation, or active status."""
    try:
        oid = uuid.UUID(officer_id)
    except ValueError:
        raise HTTPException(status_code=422, detail="Invalid officer_id UUID")

    officer_res = await session.execute(
        select(Officer)
        .options(selectinload(Officer.user), selectinload(Officer.department))
        .where(Officer.id == oid)
    )
    officer = officer_res.scalar_one_or_none()
    if not officer:
        raise HTTPException(status_code=404, detail="Officer not found")

    if department_id is not None:
        try:
            dept_uuid = uuid.UUID(department_id)
        except ValueError:
            raise HTTPException(status_code=422, detail="Invalid department_id UUID")
        dept_res = await session.execute(select(Department).where(Department.id == dept_uuid))
        if not dept_res.scalar_one_or_none():
            raise HTTPException(status_code=404, detail="Department not found")
        if dept_uuid != officer.department_id:
            # M-12 FIX: Unassign open complaints assigned to this officer to avoid orphaned tasks in old dept
            await session.execute(
                update(Complaint)
                .where(
                    Complaint.assigned_officer_id == officer.id,
                    Complaint.status.not_in([
                        ComplaintStatus.RESOLVED,
                        ComplaintStatus.CLOSED,
                        ComplaintStatus.REJECTED,
                    ]),
                )
                .values(assigned_officer_id=None, status=ComplaintStatus.SUBMITTED)
            )
            officer.department_id = dept_uuid

    if designation is not None:
        officer.designation = designation
    if is_active is not None:
        officer.is_active = is_active

    await session.commit()

    officer_res2 = await session.execute(
        select(Officer)
        .options(selectinload(Officer.user), selectinload(Officer.department))
        .where(Officer.id == oid)
    )
    officer = officer_res2.scalar_one_or_none()
    if not officer:
        raise HTTPException(status_code=404, detail="Officer record not found")
    return _officer_to_response(officer)


@router.delete("/officers/{officer_id}")
async def deactivate_officer(
    officer_id: str,
    current_user: User = Depends(require_admin),
    session: AsyncSession = Depends(get_async_session),
):
    """Deactivate an officer (soft delete). Sets is_active=False."""
    try:
        oid = uuid.UUID(officer_id)
    except ValueError:
        raise HTTPException(status_code=422, detail="Invalid officer_id UUID")

    officer_res = await session.execute(
        select(Officer).options(selectinload(Officer.user)).where(Officer.id == oid)
    )
    officer = officer_res.scalar_one_or_none()
    if not officer:
        raise HTTPException(status_code=404, detail="Officer not found")

    officer.is_active = False
    if officer.user:
        officer.user.is_active = False

    # L-13 FIX: Unassign active grievances from deactivated officer to prevent orphaned tickets
    from ..models.orm import ComplaintTimeline
    from ..models.orm.team import TaskAssignment

    open_comps_res = await session.execute(
        select(Complaint).where(
            Complaint.assigned_officer_id == officer.id,
            Complaint.status.not_in([ComplaintStatus.RESOLVED, ComplaintStatus.CLOSED, ComplaintStatus.REJECTED]),
        )
    )
    open_complaints = open_comps_res.scalars().all()
    for c in open_complaints:
        c.assigned_officer_id = None
        session.add(
            ComplaintTimeline(
                complaint_id=c.id,
                status_from=c.status.value,
                status_to=c.status.value,
                changed_by=current_user.id,
                actor_role="admin",
                notes=f"[REASSIGNMENT MANDATE] Assigned officer {officer.employee_id} deactivated. Grievance returned to unassigned departmental pool.",
            )
        )

    # Deactivate active task assignments
    await session.execute(
        update(TaskAssignment)
        .where(TaskAssignment.officer_id == officer.id, TaskAssignment.is_active.is_(True))
        .values(is_active=False)
    )

    await session.commit()
    return {"message": f"Officer {officer_id} deactivated"}


@router.post("/users/{user_id}/make-officer", response_model=OfficerResponse)
async def promote_to_officer(
    user_id: str,
    department_id: str,
    employee_id: str,
    designation: Optional[str] = None,
    current_user: User = Depends(require_admin),
    session: AsyncSession = Depends(get_async_session),
):
    """Promote an existing citizen user to officer role."""
    try:
        uid = uuid.UUID(user_id)
        dept_id = uuid.UUID(department_id)
    except ValueError:
        raise HTTPException(status_code=422, detail="Invalid UUID")

    repo = UserRepository(session)
    user = await repo.get_by_id(uid)
    if not user:
        raise HTTPException(status_code=404, detail="User not found")

    # Check employee_id uniqueness
    existing = await session.execute(select(Officer).where(Officer.employee_id == employee_id))
    if existing.scalar_one_or_none():
        raise HTTPException(status_code=400, detail="Employee ID already in use")

    user.role = UserRole.OFFICER
    new_officer = Officer(
        id=uuid.uuid4(),
        user_id=uid,
        department_id=dept_id,
        employee_id=employee_id,
        designation=designation,
    )
    session.add(new_officer)
    await session.commit()

    officer_res = await session.execute(
        select(Officer)
        .options(selectinload(Officer.user), selectinload(Officer.department))
        .where(Officer.id == new_officer.id)
    )
    officer = officer_res.scalar_one_or_none()
    if not officer:
        raise HTTPException(status_code=404, detail="Officer record not found")
    return _officer_to_response(officer)


# ──────────────────────────────────────────────────────────────────────────────
# User management
# ──────────────────────────────────────────────────────────────────────────────

@router.get("/users", response_model=List[UserResponse])
async def list_users(
    role: Optional[str] = None,
    page: int = Query(1, ge=1),
    per_page: int = Query(50, ge=1, le=200),
    current_user: User = Depends(require_admin),
    session: AsyncSession = Depends(get_async_session),
):
    """List all users with optional role filter."""
    query = select(User).order_by(User.created_at.desc())
    if role:
        try:
            role_enum = UserRole(role)
            query = query.where(User.role == role_enum)
        except ValueError:
            raise HTTPException(status_code=422, detail=f"Invalid role: {role}")

    offset = (page - 1) * per_page
    query = query.limit(per_page).offset(offset)
    res = await session.execute(query)
    return [_user_to_response(u) for u in res.scalars().all()]


@router.delete("/users/{user_id}")
async def deactivate_user(
    user_id: str,
    current_user: User = Depends(require_admin),
    session: AsyncSession = Depends(get_async_session),
):
    """Deactivate a user account (soft delete)."""
    try:
        uid = uuid.UUID(user_id)
    except ValueError:
        raise HTTPException(status_code=422, detail="Invalid UUID")

    repo = UserRepository(session)
    user = await repo.get_by_id(uid)
    if not user:
        raise HTTPException(status_code=404, detail="User not found")
    if user.id == current_user.id:
        raise HTTPException(status_code=400, detail="Cannot deactivate your own account")

    user.is_active = False
    await session.commit()
    return {"message": f"User {user.email} deactivated"}


# ──────────────────────────────────────────────────────────────────────────────
# Department management
# ──────────────────────────────────────────────────────────────────────────────

@router.get("/departments", response_model=List[DepartmentResponse])
async def list_departments(
    current_user: User = Depends(get_current_user),
    session: AsyncSession = Depends(get_async_session),
):
    """List all active departments. Available to any authenticated user."""
    repo = DepartmentRepository(session)
    departments = await repo.list_all(active_only=False)
    return [_dept_to_response(d) for d in departments]


@router.post("/departments", response_model=DepartmentResponse, status_code=201)
async def create_department(
    dept_data: DepartmentCreate,
    current_user: User = Depends(require_admin),
    session: AsyncSession = Depends(get_async_session),
):
    """Create a new government department."""
    repo = DepartmentRepository(session)
    # M-11 FIX: 409 on duplicate code or name
    existing = await repo.get_by_code(dept_data.code.upper())
    if existing:
        raise HTTPException(status_code=409, detail=f"Department code '{dept_data.code}' already exists")
    existing_name = (await session.execute(select(Department).where(Department.name == dept_data.name))).scalar_one_or_none()
    if existing_name:
        raise HTTPException(status_code=409, detail=f"Department name '{dept_data.name}' already exists")

    dept = Department(
        id=uuid.uuid4(),
        name=dept_data.name,
        code=dept_data.code.upper(),
        description=dept_data.description,
        contact_email=dept_data.contact_email,
        contact_phone=dept_data.contact_phone,
    )
    session.add(dept)
    await session.commit()
    await session.refresh(dept)
    return _dept_to_response(dept)


@router.put("/departments/{dept_id}", response_model=DepartmentResponse)
async def update_department(
    dept_id: str,
    update_data: DepartmentUpdate,
    current_user: User = Depends(require_admin),
    session: AsyncSession = Depends(get_async_session),
):
    """Update a department's metadata."""
    try:
        did = uuid.UUID(dept_id)
    except ValueError:
        raise HTTPException(status_code=422, detail="Invalid UUID")

    repo = DepartmentRepository(session)
    dept = await repo.get_by_id(did)
    if not dept:
        raise HTTPException(status_code=404, detail="Department not found")

    if update_data.name is not None:
        dept.name = update_data.name
    if update_data.description is not None:
        dept.description = update_data.description
    if update_data.contact_email is not None:
        dept.contact_email = update_data.contact_email
    if update_data.contact_phone is not None:
        dept.contact_phone = update_data.contact_phone
    if update_data.is_active is not None:
        dept.is_active = update_data.is_active

    await session.commit()
    await session.refresh(dept)
    return _dept_to_response(dept)


@router.delete("/departments/{dept_id}")
async def delete_department(
    dept_id: str,
    current_user: User = Depends(require_admin),
    session: AsyncSession = Depends(get_async_session),
):
    """Soft-delete (deactivate) a department."""
    try:
        did = uuid.UUID(dept_id)
    except ValueError:
        raise HTTPException(status_code=422, detail="Invalid UUID")

    repo = DepartmentRepository(session)
    dept = await repo.get_by_id(did)
    if not dept:
        raise HTTPException(status_code=404, detail="Department not found")

    # Check if department has active officers
    officer_res = await session.execute(
        select(func.count()).where(Officer.department_id == did, Officer.is_active.is_(True))
    )
    active_officers = officer_res.scalar() or 0
    if active_officers > 0:
        raise HTTPException(
            status_code=400,
            detail=f"Cannot delete department with {active_officers} active officer(s). Reassign officers first."
        )

    dept.is_active = False
    await session.commit()
    return {"message": f"Department '{dept.name}' deactivated"}


# ──────────────────────────────────────────────────────────────────────────────
# Field Teams management
# ──────────────────────────────────────────────────────────────────────────────

class TeamCreatePayload(BaseModel):
    name: str
    department_id: str
    code: Optional[str] = None
    team_lead_officer_id: Optional[str] = None
    ward_coverage: Optional[Union[List[str], str]] = None
    daily_capacity: int = Field(default=10, ge=1, le=500)
    contact_email: Optional[str] = None


class TeamUpdatePayload(BaseModel):
    name: Optional[str] = None
    department_id: Optional[str] = None
    code: Optional[str] = None
    team_lead_officer_id: Optional[str] = None
    ward_coverage: Optional[Union[List[str], str]] = None
    daily_capacity: Optional[int] = Field(default=None, ge=1, le=500)
    contact_email: Optional[str] = None
    is_active: Optional[bool] = None


def _parse_ward_coverage(raw: Optional[Union[List[str], str]]) -> list[str]:
    if raw is None:
        return []
    if isinstance(raw, list):
        return [str(w).strip() for w in raw if str(w).strip()]
    return [w.strip() for w in str(raw).split(",") if w.strip()]


async def _serialize_teams(session: AsyncSession, teams: list[Team]) -> list[dict]:
    if not teams:
        return []
    team_ids = [t.id for t in teams]
    dept_ids = {t.department_id for t in teams if t.department_id}

    depts_map: dict[uuid.UUID, Department] = {}
    if dept_ids:
        d_res = await session.execute(select(Department).where(Department.id.in_(dept_ids)))
        depts_map = {d.id: d for d in d_res.scalars().all()}

    lead_by_team: dict[uuid.UUID, tuple[Officer, User]] = {}
    off_res = await session.execute(
        select(Officer, User)
        .join(User, Officer.user_id == User.id)
        .where(Officer.team_id.in_(team_ids), Officer.officer_role == "team_lead")
    )
    for off, usr in off_res.all():
        if off.team_id and off.team_id not in lead_by_team:
            lead_by_team[off.team_id] = (off, usr)

    head_user_ids = {t.head_officer_id for t in teams if t.head_officer_id}
    head_users_map: dict[uuid.UUID, User] = {}
    if head_user_ids:
        u_res = await session.execute(select(User).where(User.id.in_(head_user_ids)))
        head_users_map = {u.id: u for u in u_res.scalars().all()}

    active_counts: dict[uuid.UUID, int] = {}
    cnt_res = await session.execute(
        select(Complaint.assigned_team_id, func.count(Complaint.id))
        .where(
            Complaint.assigned_team_id.in_(team_ids),
            Complaint.status.in_([
                ComplaintStatus.TEAM_ASSIGNED,
                ComplaintStatus.WORK_IN_PROGRESS,
                ComplaintStatus.REDRESSAL_REWORK,
                ComplaintStatus.RESOLUTION_SUBMITTED,
            ]),
        )
        .group_by(Complaint.assigned_team_id)
    )
    for tid, cnt in cnt_res.all():
        if tid:
            active_counts[tid] = cnt

    result = []
    for t in teams:
        dept = depts_map.get(t.department_id)
        lead_pair = lead_by_team.get(t.id)
        head_user = head_users_map.get(t.head_officer_id) if t.head_officer_id else None
        active_orders = active_counts.get(t.id, t.active_tasks or 0)
        result.append({
            "id": str(t.id),
            "name": t.name,
            "code": t.code,
            "department_id": str(t.department_id),
            "department_name": dept.name if dept else "",
            "team_lead_officer_id": str(lead_pair[0].id) if lead_pair else None,
            "team_lead_user_id": str(lead_pair[1].id) if lead_pair else (str(head_user.id) if head_user else None),
            "team_lead_name": lead_pair[1].name if lead_pair else (head_user.name if head_user else "Unassigned"),
            "ward_coverage": t.ward_coverage or [],
            "daily_capacity": t.daily_capacity,
            "active_tasks": active_orders,
            "active_work_orders": active_orders,
            "contact_email": t.contact_email,
            "is_active": t.is_active,
            "created_at": t.created_at.isoformat() if t.created_at else None,
        })
    return result


@router.get("/teams")
async def list_admin_teams(
    department_id: Optional[str] = None,
    current_user: User = Depends(require_admin),
    session: AsyncSession = Depends(get_async_session),
):
    """List field teams for admin management."""
    query = select(Team).order_by(Team.created_at.desc())
    if department_id:
        try:
            dept_uuid = uuid.UUID(department_id)
        except ValueError:
            raise HTTPException(status_code=422, detail="Invalid department_id UUID")
        query = query.where(Team.department_id == dept_uuid)

    res = await session.execute(query)
    return await _serialize_teams(session, res.scalars().all())


@router.post("/teams", status_code=201)
async def create_admin_team(
    payload: TeamCreatePayload,
    current_user: User = Depends(require_admin),
    session: AsyncSession = Depends(get_async_session),
):
    """Create a new departmental field redressal team."""
    clean_name = payload.name.strip()
    if not clean_name:
        raise HTTPException(status_code=400, detail="Team name is required")

    try:
        dept_uuid = uuid.UUID(payload.department_id)
    except ValueError:
        raise HTTPException(status_code=422, detail="Invalid department_id UUID")

    dept = await session.get(Department, dept_uuid)
    if not dept:
        raise HTTPException(status_code=404, detail="Department not found")

    code_val = (payload.code or f"{dept.code}-T-{str(uuid.uuid4())[:4]}").strip().upper()
    existing_code = (await session.execute(select(Team).where(Team.code == code_val))).scalar_one_or_none()
    if existing_code:
        raise HTTPException(status_code=409, detail=f"Team code '{code_val}' already exists")

    lead_officer: Optional[Officer] = None
    if payload.team_lead_officer_id and payload.team_lead_officer_id.strip():
        try:
            lead_uuid = uuid.UUID(payload.team_lead_officer_id.strip())
        except ValueError:
            raise HTTPException(status_code=422, detail="Invalid team_lead_officer_id UUID")
        lead_officer = await session.get(Officer, lead_uuid)
        if not lead_officer:
            raise HTTPException(status_code=404, detail="Team Lead officer not found")

    team = Team(
        id=uuid.uuid4(),
        department_id=dept_uuid,
        name=clean_name,
        code=code_val,
        daily_capacity=payload.daily_capacity,
        ward_coverage=_parse_ward_coverage(payload.ward_coverage),
        head_officer_id=lead_officer.user_id if lead_officer else None,
        contact_email=payload.contact_email.strip() if payload.contact_email else None,
        is_active=True,
    )
    session.add(team)
    await session.flush()

    if lead_officer:
        lead_officer.team_id = team.id
        lead_officer.officer_role = "team_lead"

    await session.commit()
    await session.refresh(team)
    return (await _serialize_teams(session, [team]))[0]


@router.put("/teams/{team_id}")
async def update_admin_team(
    team_id: str,
    payload: TeamUpdatePayload,
    current_user: User = Depends(require_admin),
    session: AsyncSession = Depends(get_async_session),
):
    """Update a departmental field redressal team."""
    try:
        tid = uuid.UUID(team_id)
    except ValueError:
        raise HTTPException(status_code=422, detail="Invalid team_id UUID")

    team = await session.get(Team, tid)
    if not team:
        raise HTTPException(status_code=404, detail="Team not found")

    if payload.department_id is not None:
        try:
            dept_uuid = uuid.UUID(payload.department_id)
        except ValueError:
            raise HTTPException(status_code=422, detail="Invalid department_id UUID")
        if not await session.get(Department, dept_uuid):
            raise HTTPException(status_code=404, detail="Department not found")
        team.department_id = dept_uuid

    if payload.name is not None and payload.name.strip():
        team.name = payload.name.strip()

    if payload.code is not None and payload.code.strip():
        new_code = payload.code.strip().upper()
        if new_code != team.code:
            dup = (await session.execute(select(Team).where(Team.code == new_code))).scalar_one_or_none()
            if dup:
                raise HTTPException(status_code=409, detail=f"Team code '{new_code}' already exists")
            team.code = new_code

    if payload.ward_coverage is not None:
        team.ward_coverage = _parse_ward_coverage(payload.ward_coverage)
    if payload.daily_capacity is not None:
        team.daily_capacity = payload.daily_capacity
    if payload.contact_email is not None:
        team.contact_email = payload.contact_email.strip() or None
    if payload.is_active is not None:
        team.is_active = payload.is_active

    if payload.team_lead_officer_id is not None:
        old_leads = (
            await session.execute(
                select(Officer).where(Officer.team_id == team.id, Officer.officer_role == "team_lead")
            )
        ).scalars().all()
        clean_lead = payload.team_lead_officer_id.strip()
        if not clean_lead:
            for ol in old_leads:
                ol.team_id = None
            team.head_officer_id = None
        else:
            try:
                lead_uuid = uuid.UUID(clean_lead)
            except ValueError:
                raise HTTPException(status_code=422, detail="Invalid team_lead_officer_id UUID")
            new_lead = await session.get(Officer, lead_uuid)
            if not new_lead:
                raise HTTPException(status_code=404, detail="Team Lead officer not found")
            for ol in old_leads:
                if ol.id != new_lead.id:
                    ol.team_id = None
            new_lead.team_id = team.id
            new_lead.officer_role = "team_lead"
            team.head_officer_id = new_lead.user_id

    await session.commit()
    await session.refresh(team)
    return (await _serialize_teams(session, [team]))[0]


@router.delete("/teams/{team_id}")
async def deactivate_admin_team(
    team_id: str,
    current_user: User = Depends(require_admin),
    session: AsyncSession = Depends(get_async_session),
):
    """Soft-delete (deactivate) a field team."""
    try:
        tid = uuid.UUID(team_id)
    except ValueError:
        raise HTTPException(status_code=422, detail="Invalid team_id UUID")

    team = await session.get(Team, tid)
    if not team:
        raise HTTPException(status_code=404, detail="Team not found")

    team.is_active = False
    await session.commit()
    return {"ok": True, "message": f"Team '{team.name}' deactivated"}


# ──────────────────────────────────────────────────────────────────────────────
# Category mappings
# ──────────────────────────────────────────────────────────────────────────────

@router.get("/mappings", response_model=List[CategoryMappingResponse])
async def list_category_mappings(
    current_user: User = Depends(get_current_user),
    session: AsyncSession = Depends(get_async_session),
):
    """List all category → department mappings."""
    res = await session.execute(select(CategoryMapping).order_by(CategoryMapping.category))
    mappings = res.scalars().all()
    return [
        CategoryMappingResponse(
            id=str(m.id),
            category=m.category,
            department_id=str(m.department_id),
            priority_boost=0,
        )
        for m in mappings
    ]


@router.post("/mappings", response_model=CategoryMappingResponse, status_code=201)
async def create_category_mapping(
    mapping_data: CategoryMappingCreate,
    current_user: User = Depends(require_admin),
    session: AsyncSession = Depends(get_async_session),
):
    """Map a complaint category to a department."""
    try:
        dept_id = uuid.UUID(mapping_data.department_id)
    except ValueError:
        raise HTTPException(status_code=422, detail="Invalid department UUID")

    existing = await session.execute(
        select(CategoryMapping).where(CategoryMapping.category.ilike(mapping_data.category))
    )
    if existing.scalar_one_or_none():
        raise HTTPException(status_code=400, detail=f"Category '{mapping_data.category}' already mapped")

    mapping = CategoryMapping(
        id=uuid.uuid4(),
        category=mapping_data.category,
        department_id=dept_id,
    )
    session.add(mapping)
    await session.commit()
    await session.refresh(mapping)

    return CategoryMappingResponse(
        id=str(mapping.id),
        category=mapping.category,
        department_id=str(mapping.department_id),
        priority_boost=0,
    )


@router.delete("/mappings/{mapping_id}")
async def delete_category_mapping(
    mapping_id: str,
    current_user: User = Depends(require_admin),
    session: AsyncSession = Depends(get_async_session),
):
    """Delete a category → department mapping."""
    try:
        mid = uuid.UUID(mapping_id)
    except ValueError:
        raise HTTPException(status_code=422, detail="Invalid UUID")

    res = await session.execute(select(CategoryMapping).where(CategoryMapping.id == mid))
    mapping = res.scalar_one_or_none()
    if not mapping:
        raise HTTPException(status_code=404, detail="Mapping not found")

    await session.delete(mapping)
    await session.commit()
    return {"message": "Mapping deleted"}


# ──────────────────────────────────────────────────────────────────────────────
# SLA Rules
# ──────────────────────────────────────────────────────────────────────────────

@router.get("/sla", response_model=List[SLARuleResponse])
async def list_sla_rules(
    current_user: User = Depends(require_admin),
    session: AsyncSession = Depends(get_async_session),
):
    """List all SLA resolution rules."""
    res = await session.execute(select(SLARule).order_by(SLARule.created_at))
    rules = res.scalars().all()
    return [
        SLARuleResponse(
            id=str(r.id),
            category=r.category,
            priority=r.priority,
            resolution_hours=r.resolution_hours,
            escalation_hours=r.escalation_hours,
            created_at=r.created_at,
        )
        for r in rules
    ]


@router.post("/sla", response_model=SLARuleResponse, status_code=201)
async def create_sla_rule(
    rule_data: SLARuleCreate,
    current_user: User = Depends(require_admin),
    session: AsyncSession = Depends(get_async_session),
):
    """Create a new SLA resolution rule."""
    rule = SLARule(
        id=uuid.uuid4(),
        category=rule_data.category,
        priority=rule_data.priority,
        resolution_hours=rule_data.resolution_hours,
        escalation_hours=rule_data.escalation_hours or int(rule_data.resolution_hours * 1.5),
    )
    session.add(rule)
    await session.commit()
    await session.refresh(rule)

    return SLARuleResponse(
        id=str(rule.id),
        category=rule.category,
        priority=rule.priority,
        resolution_hours=rule.resolution_hours,
        escalation_hours=rule.escalation_hours,
        created_at=rule.created_at,
    )


# ──────────────────────────────────────────────────────────────────────────────
# Admin Thematic & Spatial Clusters
# ──────────────────────────────────────────────────────────────────────────────
@router.get("/insights/clusters")
async def get_admin_clusters(
    days: int = Query(30, ge=1, le=365),
    current_user: User = Depends(require_officer),
    session: AsyncSession = Depends(get_async_session),
):
    """Thematic and spatial grievance clusters across wards for executive oversight."""
    from datetime import datetime, timezone, timedelta
    since = datetime.now(timezone.utc) - timedelta(days=days)
    res = await session.execute(
        select(
            Complaint.ward,
            Complaint.category,
            func.count(Complaint.id).label("count"),
            func.avg(Complaint.priority_score).label("avg_priority"),
        )
        .where(Complaint.created_at >= since, Complaint.ward.is_not(None))
        .group_by(Complaint.ward, Complaint.category)
        .having(func.count(Complaint.id) >= 1)
        .order_by(func.count(Complaint.id).desc())
    )
    rows = res.all()

    clusters = []
    for r in rows:
        cluster_id = f"{r.ward}_{r.category}".lower().replace(" ", "_")
        clusters.append({
            "id": cluster_id,
            "cluster_id": cluster_id,
            "title": f"Concentrated {r.category} Issues in {r.ward}",
            "cluster_title": f"Concentrated {r.category} Issues in {r.ward}",
            "ward": r.ward,
            "category": r.category,
            "count": r.count,
            "complaint_count": r.count,
            "avg_priority": round(float(r.avg_priority or 0), 2),
            "recommendation": f"Prioritize immediate maintenance inspection in {r.ward} for {r.category}.",
        })

    return clusters


@router.post("/sla/run-sweep")
async def trigger_sla_sweep(user: User = Depends(require_admin)):
    """Manually trigger the Autonomous SLA Governance sweep."""
    from app.services.sla_daemon import run_sla_governance_sweep
    result = await run_sla_governance_sweep()
    return {"message": "SLA Governance Sweep completed", **result}

