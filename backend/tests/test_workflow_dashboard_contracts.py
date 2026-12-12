"""
Contract tests for multi-role workflow dashboard projections & proof serializers.
Verifies FastAPI /api/workflow/* responses stay aligned with frontend dashboards.
"""
from datetime import datetime, timezone
import uuid
from types import SimpleNamespace

from app.models.orm.enums import MediaType, UserRole
from app.services.complaint_access import _officer_has_complaint_access, _STAFF_OFFICER_ROLES, serialize_public
from app.routers.workflow import (
    _parse_device_metadata,
    _serialize_proof_record,
    build_inspector_dashboard_payload,
    build_nodal_metrics,
    build_team_dashboard_payload,
)


def test_build_inspector_dashboard_payload_surfaces_assigned_and_verification_tasks():
    insp_id = "insp-1"
    other_id = "insp-2"
    officer_meta = {
        "id": insp_id,
        "name": "Sneha Kulkarni",
        "employee_id": "INSP-ROADS-001",
        "department_name": "Roads & Transport",
    }
    items = [
        {"id": "c1", "status": "inspection_assigned", "assigned_inspector_id": insp_id, "verification_inspector_id": None},
        {"id": "c2", "status": "inspection_rework", "assigned_inspector_id": insp_id, "verification_inspector_id": None},
        {"id": "c3", "status": "verification_assigned", "assigned_inspector_id": other_id, "verification_inspector_id": insp_id},
        {"id": "c4", "status": "verification_assigned", "assigned_inspector_id": insp_id, "verification_inspector_id": None},
        {"id": "c5", "status": "inspection_submitted", "assigned_inspector_id": insp_id, "verification_inspector_id": None},
    ]

    payload = build_inspector_dashboard_payload(insp_id, officer_meta, items)

    assert payload["inspector_id"] == insp_id
    assert payload["officer"]["employee_id"] == "INSP-ROADS-001"
    assert [c["id"] for c in payload["initial_inspections"]] == ["c1", "c2"]
    assert [c["id"] for c in payload["post_verifications"]] == ["c3", "c4"]
    assert [c["id"] for c in payload["rework_items"]] == ["c2"]
    assert [c["id"] for c in payload["all_tasks"]] == ["c1", "c2", "c3", "c4", "c5"]
    assert payload["metrics"] == {
        "initial_pending": 2,
        "post_verification_pending": 2,
        "rework_requested": 1,
        "completed_or_submitted": 1,
        "total_my_tasks": 5,
    }


def test_build_team_dashboard_payload_partitions_work_orders():
    team_meta = {
        "id": "team-1",
        "name": "Road Rapid Squad",
        "code": "TEAM-RDS-01",
        "daily_capacity": 6,
    }
    items = [
        {"id": "t1", "status": "team_assigned"},
        {"id": "t2", "status": "work_in_progress"},
        {"id": "t3", "status": "redressal_rework"},
        {"id": "t4", "status": "verification_assigned"},
        {"id": "t5", "status": "resolved"},
    ]

    payload = build_team_dashboard_payload(team_meta, items)

    assert payload["team"]["active_work_orders"] == 3
    assert [c["id"] for c in payload["assigned_orders"]] == ["t1"]
    assert [c["id"] for c in payload["in_progress_orders"]] == ["t2"]
    assert [c["id"] for c in payload["rework_orders"]] == ["t3"]
    assert [c["id"] for c in payload["submitted_orders"]] == ["t4", "t5"]
    assert payload["metrics"] == {
        "assigned": 1,
        "in_progress": 1,
        "rework_required": 1,
        "submitted_or_resolved": 2,
        "total_orders": 5,
    }


def test_build_nodal_metrics_counts_all_lifecycle_buckets():
    items = [
        {"status": "submitted"},
        {"status": "inspection_assigned"},
        {"status": "inspection_rework"},
        {"status": "inspection_submitted"},
        {"status": "inspection_verified"},
        {"status": "team_assigned"},
        {"status": "verification_submitted"},
        {"status": "resolved"},
    ]
    assert build_nodal_metrics(items) == {
        "total": 8,
        "new_intake": 1,
        "inspection_in_flight": 2,
        "inspection_review": 1,
        "ready_for_team": 1,
        "active_field_work": 1,
        "final_approval": 1,
        "resolved": 1,
    }


def test_serialize_proof_record_extracts_stage_gps_and_url():
    media_id = uuid.uuid4()
    uploader_id = uuid.uuid4()
    complaint = SimpleNamespace(
        latitude=19.0176,
        longitude=72.8562,
        description="Citizen reported pothole",
        resolution_remarks="Filled and compacted",
    )
    media = SimpleNamespace(
        id=media_id,
        media_type=MediaType.INSPECTION_PHOTO,
        file_name="site_check.jpg",
        s3_key="proofs/site_check.jpg",
        latitude=19.0176,
        longitude=72.8562,
        device_info="Inspection Officer Field Desk | gps_source=exif_gps | accuracy=8.5m",
        captured_at=datetime(2026, 11, 30, 12, 0, tzinfo=timezone.utc),
        created_at=datetime(2026, 11, 30, 12, 0, tzinfo=timezone.utc),
        uploaded_by=uploader_id,
    )

    assert _parse_device_metadata(media.device_info) == ("exif_gps", 8.5)
    group_key, rec = _serialize_proof_record(
        media,
        complaint,
        "Sneha Kulkarni",
        {"initial_inspection": "Depth measured 12cm"},
    )
    assert group_key == "inspection"
    assert rec["stage"] == "initial_inspection"
    assert rec["url"] == f"/api/media/{media_id}"
    assert rec["gps_source"] == "exif_gps"
    assert rec["gps_accuracy_m"] == 8.5
    assert rec["distance_meters"] == 0
    assert rec["uploaded_by_name"] == "Sneha Kulkarni"
    assert rec["notes"] == "Depth measured 12cm"


def test_officer_visibility_includes_workflow_roles_and_assignments():
    dept_a = uuid.uuid4()
    dept_b = uuid.uuid4()
    team_id = uuid.uuid4()
    inspector = SimpleNamespace(id=uuid.uuid4(), department_id=dept_a, team_id=None)
    team_lead = SimpleNamespace(id=uuid.uuid4(), department_id=dept_b, team_id=team_id)

    for role in (
        UserRole.NODAL_OFFICER,
        UserRole.INSPECTION_OFFICER,
        UserRole.TEAM_LEAD,
        UserRole.OFFICER,
        UserRole.SUPERVISOR,
    ):
        assert role in _STAFF_OFFICER_ROLES

    private_assigned = SimpleNamespace(
        department_id=dept_b,
        assigned_officer_id=None,
        nodal_officer_id=None,
        assigned_inspector_id=inspector.id,
        verification_inspector_id=None,
        assigned_team_id=team_id,
    )
    assert _officer_has_complaint_access(inspector, private_assigned) is True
    assert _officer_has_complaint_access(team_lead, private_assigned) is True

    other_dept = SimpleNamespace(
        department_id=dept_b,
        assigned_officer_id=None,
        nodal_officer_id=None,
        assigned_inspector_id=uuid.uuid4(),
        verification_inspector_id=None,
        assigned_team_id=uuid.uuid4(),
    )
    assert _officer_has_complaint_access(inspector, other_dept) is False


def test_serialize_public_includes_comment_count_and_all_media_stages():
    media_cit = SimpleNamespace(id=uuid.uuid4(), media_type=MediaType.PROOF_PHOTO)
    media_insp = SimpleNamespace(id=uuid.uuid4(), media_type=MediaType.INSPECTION_PHOTO)
    media_res = SimpleNamespace(id=uuid.uuid4(), media_type=MediaType.RESOLUTION_PHOTO)
    media_ver = SimpleNamespace(id=uuid.uuid4(), media_type=MediaType.VERIFICATION_PHOTO)
    complaint = SimpleNamespace(
        id=uuid.uuid4(),
        complaint_number="SS-2026-999999",
        title="Broken pipe",
        category="Water Supply",
        sub_category="Pipe Leak",
        description="Water leaking continuously",
        ward="Ward 12",
        city="Mumbai",
        latitude=19.0178,
        longitude=72.8478,
        priority=SimpleNamespace(value="high"),
        status=SimpleNamespace(value="resolved"),
        department_id=uuid.uuid4(),
        department=SimpleNamespace(name="Water Supply"),
        vote_count=7,
        comment_count=3,
        media=[media_cit, media_insp, media_res, media_ver],
        resolution_remarks="Pipe sealed",
        action_taken_report="Replaced valve",
        satisfaction_status=None,
        appeal_level=0,
        created_at=datetime(2026, 11, 30, 10, 0, tzinfo=timezone.utc),
        updated_at=None,
        resolved_at=None,
        sla_deadline=None,
        is_public=True,
    )

    out = serialize_public(complaint)
    assert out["upvotes"] == 7
    assert out["has_upvoted"] is False
    assert out["comment_count"] == 3
    assert out["citizen_evidence"] == [f"/api/media/{media_cit.id}"]
    assert out["inspection_images"] == [f"/api/media/{media_insp.id}"]
    assert out["resolution_proof"] == [f"/api/media/{media_res.id}"]
    assert out["verification_proof"] == [f"/api/media/{media_ver.id}"]


def test_sla_daemon_schedule_email_matches_notification_signature():
    import ast
    import inspect
    from pathlib import Path
    from app.services.notification_service import schedule_citizen_stage_email

    sig_params = set(inspect.signature(schedule_citizen_stage_email).parameters)
    files_to_check = [
        Path(__file__).resolve().parents[1] / "app" / "services" / "sla_daemon.py",
        Path(__file__).resolve().parents[1] / "app" / "routers" / "workflow.py",
        Path(__file__).resolve().parents[1] / "app" / "repositories" / "complaint_repo.py",
    ]
    checked = 0
    for file_path in files_to_check:
        tree = ast.parse(file_path.read_text(encoding="utf-8"))
        for node in ast.walk(tree):
            if isinstance(node, ast.Call) and isinstance(node.func, ast.Name) and node.func.id == "schedule_citizen_stage_email":
                kw_names = {kw.arg for kw in node.keywords if kw.arg is not None}
                assert kw_names <= sig_params, f"{file_path.name} passed unexpected kwargs: {kw_names - sig_params}"
                checked += 1
    assert checked >= 3


def test_admin_router_exposes_field_teams_crud_routes():
    from app.routers.admin import router as admin_router

    team_methods = {
        (route.path, method)
        for route in admin_router.routes
        for method in getattr(route, "methods", set())
        if "/teams" in getattr(route, "path", "")
    }
    assert ("/api/admin/teams", "GET") in team_methods
    assert ("/api/admin/teams", "POST") in team_methods
    assert ("/api/admin/teams/{team_id}", "PUT") in team_methods
    assert ("/api/admin/teams/{team_id}", "DELETE") in team_methods


def test_notifications_router_exposes_channel_preferences_and_logs_routes():
    from app.routers.notifications import router as notif_router

    notif_routes = {
        (route.path, method)
        for route in notif_router.routes
        for method in getattr(route, "methods", set())
    }
    assert ("/api/notifications/preferences", "GET") in notif_routes
    assert ("/api/notifications/preferences", "PUT") in notif_routes
    assert ("/api/notifications/logs", "GET") in notif_routes
    assert ("/api/notifications/dispatch/gmail", "POST") in notif_routes
    assert ("/api/notifications/dispatch/whatsapp", "POST") in notif_routes
    assert ("/api/notifications/test", "POST") in notif_routes


def test_serialize_complaint_refreshes_expired_attributes():
    from app.routers import workflow

    called = []

    class _FakeSession:
        async def refresh(self, obj):
            called.append(("refresh", obj))

    async def _fake_serialize_many(_sess, items):
        called.append(("serialize_many", items))
        return [{"id": items[0].id}]

    orig = workflow._serialize_complaints
    workflow._serialize_complaints = _fake_serialize_many
    try:
        dummy = SimpleNamespace(id="c-1")
        coro = workflow._serialize_complaint(_FakeSession(), dummy)
        try:
            coro.send(None)
            raise AssertionError("Expected coroutine to complete without awaiting I/O")
        except StopIteration as exc:
            out = exc.value
        assert out == {"id": "c-1"}
        assert called == [("refresh", dummy), ("serialize_many", [dummy])]
    finally:
        workflow._serialize_complaints = orig


def test_ai_bridge_health_snapshot_and_yolo_entry_contract():
    import importlib.util
    from pathlib import Path

    ai_bridge_path = Path(__file__).resolve().parents[1] / "app" / "services" / "ai_bridge.py"
    spec = importlib.util.spec_from_file_location("app.services._ai_bridge_contract", ai_bridge_path)
    assert spec is not None and spec.loader is not None
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)

    snap = mod.AIBridge.get_health_snapshot(persisted_inferences=5)
    for key in (
        "distilbert",
        "sbert",
        "yolo",
        "total_inferences",
        "avg_latency_ms",
        "fallback_rate",
        "components",
    ):
        assert key in snap, f"Missing health key: {key}"
    assert isinstance(snap["distilbert"], bool)
    assert isinstance(snap["sbert"], bool)
    assert isinstance(snap["yolo"], bool)
    assert snap["total_inferences"] >= 5
    assert isinstance(snap["avg_latency_ms"], (int, float))
    assert isinstance(snap["fallback_rate"], (int, float))

    entry = mod.format_yolo_media_entry(
        {
            "detected_classes": ["pothole", "car"],
            "detections": [{"label": "pothole", "confidence": 0.91}],
            "object_count": 1,
            "confidence_avg": 0.91,
            "quality_flag": "ok",
            "relevance": {"relevance_score": 0.88},
            "visual_severity": {"severity_label": "High"},
        }
    )
    assert entry["yolo_labels"] == ["pothole", "car"]
    assert entry["detections"] == [{"label": "pothole", "confidence": 0.91}]
    assert entry["object_count"] == 1
    assert entry["confidence"] == 0.91
    assert entry["quality_flag"] == "ok"
    assert entry["relevance_score"] == 0.88
    assert entry["visual_severity"] == "High"


def test_ai_routers_wire_health_and_yolo_analysis():
    import ast
    from pathlib import Path
    from app.routers.ai_insights import router as ai_router

    ai_routes = {
        (route.path, method)
        for route in ai_router.routes
        for method in getattr(route, "methods", set())
    }
    assert ("/api/ai/health", "GET") in ai_routes
    assert ("/api/ai/admin/model-health", "GET") in ai_routes
    assert ("/api/ai/complaint/{complaint_id}/image-analysis", "GET") in ai_routes

    backend_dir = Path(__file__).resolve().parents[1]
    ai_insights_src = (backend_dir / "app" / "routers" / "ai_insights.py").read_text(encoding="utf-8")
    citizens_src = (backend_dir / "app" / "routers" / "citizens.py").read_text(encoding="utf-8")

    ai_tree = ast.parse(ai_insights_src)
    ai_attrs = {node.attr for node in ast.walk(ai_tree) if isinstance(node, ast.Attribute)}
    ai_names = {node.id for node in ast.walk(ai_tree) if isinstance(node, ast.Name)}
    assert "get_health_snapshot" in ai_attrs
    assert "classify_complaint_async" in ai_attrs
    assert "upsert_yolo_media_analysis" in ai_names

    cit_tree = ast.parse(citizens_src)
    cit_attrs = {node.attr for node in ast.walk(cit_tree) if isinstance(node, ast.Attribute)}
    cit_names = {node.id for node in ast.walk(cit_tree) if isinstance(node, ast.Name)}
    assert "classify_complaint_async" in cit_attrs
    assert "get_similar_complaints_async" in cit_attrs
    assert "upsert_yolo_media_analysis" in cit_names
