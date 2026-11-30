from pydantic import BaseModel, Field
from typing import Optional, List, Dict, Any
from datetime import datetime


class ComplaintBase(BaseModel):
    title: str = Field(..., min_length=5, max_length=500, description="Brief summary of the issue")
    description: str = Field(..., min_length=10, max_length=5000, description="Detailed grievance description")
    location: str = Field(..., min_length=3, max_length=255, description="Street or landmark location")
    ward: Optional[str] = Field(None, max_length=100)
    is_public: Optional[bool] = True
    latitude: Optional[float] = Field(None, ge=-90.0, le=90.0)
    longitude: Optional[float] = Field(None, ge=-180.0, le=180.0)


class ComplaintCreate(ComplaintBase):
    """Schema for creating a new complaint. Category and priority are system-assigned."""
    category: Optional[str] = None  # optional: AI will detect if not provided


class ComplaintUpdate(BaseModel):
    """Schema for updating a complaint (officer/admin)."""
    status: Optional[str] = None
    remarks: Optional[str] = None
    notes: Optional[str] = None
    assigned_officer_id: Optional[str] = None


class ComplaintFeedback(BaseModel):
    """Schema for a citizen submitting feedback on a resolved complaint."""
    rating: int = Field(..., ge=1, le=5, description="1 to 5 star rating")
    feedback_text: Optional[str] = Field(None, max_length=2000)
    comment: Optional[str] = Field(None, max_length=2000)
    satisfied: Optional[bool] = None


class ComplaintAppeal(BaseModel):
    """Schema for citizen filing an appeal."""
    reason: str = Field(..., min_length=10, max_length=2000, description="Detailed reason for appeal")


class ComplaintAIResponse(BaseModel):
    """AI classification preview response."""
    category: str
    priority: str
    priority_score: float
    urgency_score: int
    confidence: int
    department_id: Optional[str] = None

    class Config:
        from_attributes = True


class StatusLogResponse(BaseModel):
    id: Optional[str] = None
    complaint_id: Optional[str] = None
    from_status: Optional[str] = None
    to_status: str
    remarks: Optional[str] = None
    updated_by: Optional[str] = None
    created_at: datetime

    class Config:
        from_attributes = True


class SLAEventResponse(BaseModel):
    id: str
    complaint_id: str
    event_type: str
    sla_hours: Optional[int] = None
    previous_deadline: Optional[datetime] = None
    new_deadline: Optional[datetime] = None
    actor_id: Optional[str] = None
    actor_role: Optional[str] = None
    notes: Optional[str] = None
    created_at: datetime

    class Config:
        from_attributes = True


class ComplaintResponse(BaseModel):
    id: str
    complaint_number: Optional[str] = None  # H-11 FIX: tracking number was missing
    user_id: Optional[str] = None
    title: str
    category: str
    subcategory: Optional[str] = None
    description: str
    location: Optional[str] = None
    ward: Optional[str] = None
    latitude: Optional[float] = None
    longitude: Optional[float] = None
    is_public: Optional[bool] = True

    priority: Any
    priority_score: Optional[float] = 0.0
    urgency_score: Optional[int] = 0
    ai_confidence: Optional[float] = None
    status: Any
    department_id: Optional[str] = None
    assigned_officer_id: Optional[str] = None

    # H-08 / H-09 FIX: Separate AI priority vs human verified priority
    ai_priority: Optional[Any] = None
    ai_priority_score: Optional[float] = 0.0

    # H-11 / H-01 FIX: SLA & appeal fields & immutable ledger
    sla_started_at: Optional[Any] = None
    sla_breached: Optional[bool] = None
    appeal_level: Optional[int] = None
    action_taken_report: Optional[str] = None

    upvotes: Optional[int] = 0
    has_upvoted: Optional[bool] = False
    comment_count: Optional[int] = 0
    attachments: Optional[List] = None
    citizen_evidence: Optional[List] = None
    inspection_images: Optional[List] = None
    resolution_proof: Optional[List] = None
    verification_proof: Optional[List] = None
    proof_records: Optional[List[Dict[str, Any]]] = None
    resolution_remarks: Optional[str] = None
    citizen_rating: Optional[int] = None
    feedback_text: Optional[str] = None

    created_at: Optional[Any] = None
    updated_at: Optional[Any] = None
    resolved_at: Optional[Any] = None
    deadline: Optional[Any] = None

    # Populated on detail view
    user: Optional[Dict[str, Any]] = None
    status_logs: Optional[List[Any]] = []
    status_history: Optional[List[Any]] = []
    sla_events: Optional[List[Any]] = []
    tasks: Optional[List[Dict[str, Any]]] = []

    class Config:
        from_attributes = True


class ComplaintListResponse(BaseModel):
    complaints: List[ComplaintResponse]
    total: int
    page: int
    per_page: int


class ComplaintStats(BaseModel):
    """Statistics for admin dashboard."""
    total: int
    submitted: int = 0
    verified: int = 0
    assigned: int = 0
    in_progress: int = 0
    resolved: int = 0
    closed: int = 0
    reopened: int = 0
    appealed: int = 0
    by_category: dict
    by_priority: dict


class TaskResponse(BaseModel):
    id: str
    complaint_id: str
    department_id: str
    department_name: Optional[str] = None
    assigned_officer_id: Optional[str] = None
    status: str
    notes: Optional[str] = None
    resolution_notes: Optional[str] = None
    created_at: datetime
    updated_at: datetime
    completed_at: Optional[datetime] = None
    # complaint context included on detail views
    complaint_title: Optional[str] = None
    complaint_description: Optional[str] = None
    complaint_status: Optional[str] = None
    complaint_priority: Optional[str] = None
    complaint_location: Optional[str] = None

    class Config:
        from_attributes = True


class TaskUpdate(BaseModel):
    status: Optional[str] = None
    notes: Optional[str] = None
    resolution_notes: Optional[str] = None
    assigned_officer_id: Optional[str] = None


class AuditLogResponse(BaseModel):
    id: str
    action: str
    entity_type: str
    entity_id: str
    actor_id: Optional[str] = None
    actor_role: Optional[str] = None
    details: Optional[Dict[str, Any]] = None
    created_at: datetime

    class Config:
        from_attributes = True
