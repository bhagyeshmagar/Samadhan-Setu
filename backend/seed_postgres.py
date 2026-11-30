"""
Seed Data Script for Samadhan Setu PostgreSQL Database
======================================================
Seeds demo departments, users, officers, teams, complaints with GPS coordinates,
timelines, SLA rules, and category mappings into PostgreSQL.

Run: python seed_postgres.py
"""
import sys
import os
import uuid
import asyncio
from datetime import datetime, timedelta, timezone

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8")

from sqlalchemy import select
from app.db.session import async_engine, AsyncSessionLocal
from app.models.orm import (
    User,
    UserRole,
    Department,
    CategoryMapping,
    SLARule,
    Officer,
    Team,
    Complaint,
    ComplaintStatus,
    ComplaintPriority,
    ComplaintTimeline,
    ComplaintMedia,
    MediaType,
    AuditLog,
)
from app.auth import get_password_hash

async def _ensure_workflow_demo_roster(session, pwd: str) -> None:
    """Idempotently ensure all multi-role demo accounts, teams, and officers exist."""
    depts = (await session.execute(select(Department))).scalars().all()
    dept_by_name = {d.name: d for d in depts}
    roads_dept = dept_by_name.get("Roads & Transport")
    water_dept = dept_by_name.get("Water Supply")
    elec_dept = dept_by_name.get("Electricity")

    if not roads_dept:
        return

    user_specs = [
        ("citizen@demo.com", "9876543210", "Rajesh Kumar", UserRole.CITIZEN, "Ward 12 - Dadar", "400028"),
        ("priya@demo.com", "9876543211", "Priya Sharma", UserRole.CITIZEN, "Ward 8 - Andheri", "400058"),
        ("nodal@roads.gov.in", "9876543220", "Amit Verma", UserRole.NODAL_OFFICER, "Ward 12 - Dadar", None),
        ("inspector1@roads.gov.in", "9876543223", "Sneha Kulkarni", UserRole.INSPECTION_OFFICER, "Ward 12 - Dadar", None),
        ("inspector2@roads.gov.in", "9876543224", "Rohan Patil", UserRole.INSPECTION_OFFICER, "Ward 14 - Mahim", None),
        ("teamlead1@roads.gov.in", "9876543225", "Suresh Jadhav", UserRole.TEAM_LEAD, "Ward 12 - Dadar", None),
        ("teamlead2@roads.gov.in", "9876543226", "Deepak Pawar", UserRole.TEAM_LEAD, "Ward 14 - Mahim", None),
        ("nodal@water.gov.in", "9876543221", "Sunita Devi", UserRole.NODAL_OFFICER, "Ward 8 - Andheri", None),
        ("nodal@electricity.gov.in", "9876543222", "Ramesh Gupta", UserRole.NODAL_OFFICER, "Ward 5 - Bandra", None),
        ("supervisor@samadhan.gov.in", "9876543205", "Vikram Deshmukh", UserRole.SUPERVISOR, "Ward 12 - Dadar", None),
        ("admin@samadhan.gov.in", "9876543200", "District Collector", UserRole.ADMIN, None, None),
    ]

    users_by_email = {}
    created_users = 0
    for email, phone, name, role, ward, pincode in user_specs:
        existing = (await session.execute(select(User).where(User.email == email))).scalar_one_or_none()
        if existing:
            users_by_email[email] = existing
            continue
        phone_taken = (
            await session.execute(select(User.id).where(User.phone == phone))
        ).scalar_one_or_none()
        user = User(
            id=uuid.uuid4(),
            email=email,
            phone=None if phone_taken else phone,
            name=name,
            password_hash=pwd,
            role=role,
            ward=ward,
            city="Mumbai",
            state="Maharashtra",
            pincode=pincode,
            is_verified=True,
        )
        session.add(user)
        users_by_email[email] = user
        created_users += 1

    await session.flush()

    team_specs = [
        ("TEAM-ROADS-DDR", "Dadar Quick Response Pothole Squad", roads_dept.id, 15, 2, ["Ward 12 - Dadar"], "teamlead1@roads.gov.in", "roads.dadar@samadhan.gov.in"),
        ("TEAM-ROADS-MHM", "Mahim Drain & Resurfacing Squad", roads_dept.id, 12, 1, ["Ward 14 - Mahim"], "teamlead2@roads.gov.in", "roads.mahim@samadhan.gov.in"),
    ]
    teams_by_code = {}
    for code, tname, dept_id, cap, active, wards, lead_email, contact in team_specs:
        t = (await session.execute(select(Team).where(Team.code == code))).scalar_one_or_none()
        if not t:
            t = Team(
                id=uuid.uuid4(),
                department_id=dept_id,
                name=tname,
                code=code,
                daily_capacity=cap,
                active_tasks=active,
                ward_coverage=wards,
                head_officer_id=users_by_email[lead_email].id,
                contact_email=contact,
            )
            session.add(t)
        teams_by_code[code] = t

    await session.flush()

    officer_specs = [
        ("nodal@roads.gov.in", roads_dept.id, "NODAL-ROADS-001", "Nodal Officer (Roads & Transport)", "nodal_officer", None, ["Ward 12 - Dadar", "Ward 14 - Mahim"], 25, 4, 89, 4.7),
        ("inspector1@roads.gov.in", roads_dept.id, "INSP-ROADS-001", "Junior Inspection Engineer (Zone A)", "inspection_officer", None, ["Ward 12 - Dadar"], 15, 2, 42, 4.8),
        ("inspector2@roads.gov.in", roads_dept.id, "INSP-ROADS-002", "Field Site Inspector (Zone B)", "inspection_officer", None, ["Ward 14 - Mahim"], 15, 1, 37, 4.6),
        ("teamlead1@roads.gov.in", roads_dept.id, "TL-ROADS-001", "Team Lead — Dadar Pothole Squad", "team_lead", teams_by_code["TEAM-ROADS-DDR"].id, ["Ward 12 - Dadar"], 15, 2, 58, 4.7),
        ("teamlead2@roads.gov.in", roads_dept.id, "TL-ROADS-002", "Team Lead — Mahim Resurfacing Squad", "team_lead", teams_by_code["TEAM-ROADS-MHM"].id, ["Ward 14 - Mahim"], 12, 1, 31, 4.5),
        ("supervisor@samadhan.gov.in", roads_dept.id, "SUP-ROADS-001", "Appellate Supervisor (Civic Governance)", "supervisor", None, ["Ward 12 - Dadar", "Ward 14 - Mahim"], 20, 0, 15, 4.9),
    ]
    if water_dept:
        officer_specs.append(("nodal@water.gov.in", water_dept.id, "NODAL-WATER-001", "Nodal Officer (Water Works)", "nodal_officer", None, ["Ward 8 - Andheri", "Ward 9 - Juhu"], 20, 2, 64, 4.5))
    if elec_dept:
        officer_specs.append(("nodal@electricity.gov.in", elec_dept.id, "NODAL-ELEC-001", "Nodal Officer (Electrical)", "nodal_officer", None, ["Ward 5 - Bandra"], 15, 1, 112, 4.8))

    created_officers = 0
    for email, dept_id, emp_id, designation, orole, tid, wards, max_c, act_c, res_c, rating in officer_specs:
        u = users_by_email[email]
        existing_off = (
            await session.execute(
                select(Officer).where((Officer.user_id == u.id) | (Officer.employee_id == emp_id))
            )
        ).scalar_one_or_none()
        if not existing_off:
            session.add(
                Officer(
                    id=uuid.uuid4(),
                    user_id=u.id,
                    department_id=dept_id,
                    employee_id=emp_id,
                    designation=designation,
                    officer_role=orole,
                    team_id=tid,
                    jurisdiction_wards=wards,
                    max_active_complaints=max_c,
                    current_active_count=act_c,
                    total_resolved=res_c,
                    rating=rating,
                )
            )
            created_officers += 1

    await session.commit()
    if created_users or created_officers:
        print(f"✓ Synced multi-role roster (+{created_users} users, +{created_officers} officers)")


def _ensure_demo_proof_file() -> None:
    """Ensure the seeded demo proof JPEG exists on disk when seeded DB rows reference it."""
    proof_dir = os.path.join(os.path.dirname(os.path.abspath(__file__)), "uploads", "proofs", "2026", "10")
    os.makedirs(proof_dir, exist_ok=True)
    proof_file_path = os.path.join(proof_dir, "pothole_dadar_proof.jpg")
    if not os.path.exists(proof_file_path):
        try:
            from PIL import Image, ImageDraw
            img = Image.new("RGB", (640, 480), color=(70, 76, 84))
            d = ImageDraw.Draw(img)
            d.rectangle([140, 150, 500, 340], fill=(45, 48, 54), outline=(255, 148, 66), width=4)
            d.text((40, 40), "Sample Pothole Evidence - Dadar (SS-2026-001001)", fill=(255, 255, 255))
            d.text((40, 430), "Lat 19.017800°  Long 72.847800°  Ward 12 - Dadar", fill=(240, 240, 240))
            img.save(proof_file_path, "JPEG")
        except Exception:
            with open(proof_file_path, "wb") as pf:
                pf.write(b"\xff\xd8\xff\xe0\x00\x10JFIF\x00\x01\x01\x01\x00`\x00`\x00\x00\xff\xdb\x00C\x00\xff\xd9")


async def seed_data():
    from app.config import settings
    env = (os.environ.get("ENVIRONMENT") or os.environ.get("ENV") or settings.ENVIRONMENT or "development").lower()
    if env not in ("development", "dev", "local", "test"):
        print(f"❌ Refusing to run seed_postgres in non-development environment ('{env}').")
        sys.exit(1)

    print("🌱 Connecting to PostgreSQL to seed demo data...")
    now = datetime.now(timezone.utc)
    default_pwd = os.getenv("SEED_DEFAULT_PASSWORD", "demo123")
    pwd = get_password_hash(default_pwd)

    async with AsyncSessionLocal() as session:
        # Check if already seeded; still ensure missing workflow demo accounts exist
        res = await session.execute(select(User).where(User.email == "admin@samadhan.gov.in"))
        if res.scalars().first():
            await _ensure_workflow_demo_roster(session, pwd)
            _ensure_demo_proof_file()
            print("Database already seeded; verified all multi-role demo accounts.")
            return

        # 1. DEPARTMENTS
        departments = [
            Department(
                id=uuid.uuid4(),
                name="Roads & Transport",
                code="dept_roads",
                description="Road maintenance, potholes, traffic signals, bridges",
                contact_email="roads@samadhan.gov.in",
                contact_phone="022-24301111",
                city="Mumbai",
                state="Maharashtra",
                sla_high=24,
                sla_medium=72,
                sla_low=168,
            ),
            Department(
                id=uuid.uuid4(),
                name="Water Supply",
                code="dept_water",
                description="Water supply, drainage, sewage, pipes",
                contact_email="water@samadhan.gov.in",
                contact_phone="022-24302222",
                city="Mumbai",
                state="Maharashtra",
                sla_high=12,
                sla_medium=48,
                sla_low=120,
            ),
            Department(
                id=uuid.uuid4(),
                name="Electricity",
                code="dept_electricity",
                description="Power supply, streetlights, transformers",
                contact_email="electricity@samadhan.gov.in",
                contact_phone="022-24303333",
                city="Mumbai",
                state="Maharashtra",
                sla_high=8,
                sla_medium=24,
                sla_low=72,
            ),
            Department(
                id=uuid.uuid4(),
                name="Sanitation & Waste",
                code="dept_sanitation",
                description="Garbage collection, waste disposal, cleaning",
                contact_email="sanitation@samadhan.gov.in",
                contact_phone="022-24304444",
                city="Mumbai",
                state="Maharashtra",
                sla_high=12,
                sla_medium=36,
                sla_low=96,
            ),
            Department(
                id=uuid.uuid4(),
                name="Health & Safety",
                code="dept_health",
                description="Public health, mosquito control, food inspection",
                contact_email="health@samadhan.gov.in",
                contact_phone="022-24305555",
                city="Mumbai",
                state="Maharashtra",
                sla_high=6,
                sla_medium=24,
                sla_low=48,
            ),
        ]
        session.add_all(departments)
        await session.flush()
        print("✓ Created 5 Departments")

        dept_map = {d.name: d for d in departments}

        # 2. CATEGORY MAPPINGS
        mappings = [
            CategoryMapping(category="Roads & Transport", department_id=dept_map["Roads & Transport"].id),
            CategoryMapping(category="Water Supply", department_id=dept_map["Water Supply"].id),
            CategoryMapping(category="Electricity", department_id=dept_map["Electricity"].id),
            CategoryMapping(category="Sanitation & Waste", department_id=dept_map["Sanitation & Waste"].id),
            CategoryMapping(category="Health & Safety", department_id=dept_map["Health & Safety"].id),
            CategoryMapping(category="General", department_id=dept_map["Roads & Transport"].id),
        ]
        session.add_all(mappings)

        # 3. SLA RULES
        sla_rules = [
            SLARule(category=None, priority="High", resolution_hours=120, escalation_hours=72),
            SLARule(category=None, priority="Medium", resolution_hours=168, escalation_hours=120),
            SLARule(category=None, priority="Low", resolution_hours=504, escalation_hours=360),
            SLARule(category="Health & Safety", priority=None, resolution_hours=72, escalation_hours=48),
            SLARule(category=None, priority="Critical", resolution_hours=72, escalation_hours=48),
        ]
        session.add_all(sla_rules)

        # 4. USERS
        citizen1 = User(
            id=uuid.uuid4(),
            email="citizen@demo.com",
            phone="9876543210",
            name="Rajesh Kumar",
            password_hash=pwd,
            role=UserRole.CITIZEN,
            ward="Ward 12 - Dadar",
            city="Mumbai",
            state="Maharashtra",
            pincode="400028",
            is_verified=True,
        )
        citizen2 = User(
            id=uuid.uuid4(),
            email="priya@demo.com",
            phone="9876543211",
            name="Priya Sharma",
            password_hash=pwd,
            role=UserRole.CITIZEN,
            ward="Ward 8 - Andheri",
            city="Mumbai",
            state="Maharashtra",
            pincode="400058",
            is_verified=True,
        )
        nodal_roads_user = User(
            id=uuid.uuid4(),
            email="nodal@roads.gov.in",
            phone="9876543220",
            name="Amit Verma",
            password_hash=pwd,
            role=UserRole.NODAL_OFFICER,
            ward="Ward 12 - Dadar",
            city="Mumbai",
            state="Maharashtra",
            is_verified=True,
        )
        inspector1_roads_user = User(
            id=uuid.uuid4(),
            email="inspector1@roads.gov.in",
            phone="9876543223",
            name="Sneha Kulkarni",
            password_hash=pwd,
            role=UserRole.INSPECTION_OFFICER,
            ward="Ward 12 - Dadar",
            city="Mumbai",
            state="Maharashtra",
            is_verified=True,
        )
        inspector2_roads_user = User(
            id=uuid.uuid4(),
            email="inspector2@roads.gov.in",
            phone="9876543224",
            name="Rohan Patil",
            password_hash=pwd,
            role=UserRole.INSPECTION_OFFICER,
            ward="Ward 14 - Mahim",
            city="Mumbai",
            state="Maharashtra",
            is_verified=True,
        )
        teamlead1_roads_user = User(
            id=uuid.uuid4(),
            email="teamlead1@roads.gov.in",
            phone="9876543225",
            name="Suresh Jadhav",
            password_hash=pwd,
            role=UserRole.TEAM_LEAD,
            ward="Ward 12 - Dadar",
            city="Mumbai",
            state="Maharashtra",
            is_verified=True,
        )
        teamlead2_roads_user = User(
            id=uuid.uuid4(),
            email="teamlead2@roads.gov.in",
            phone="9876543226",
            name="Deepak Pawar",
            password_hash=pwd,
            role=UserRole.TEAM_LEAD,
            ward="Ward 14 - Mahim",
            city="Mumbai",
            state="Maharashtra",
            is_verified=True,
        )
        officer_roads_user = nodal_roads_user
        officer_water_user = User(
            id=uuid.uuid4(),
            email="nodal@water.gov.in",
            phone="9876543221",
            name="Sunita Devi",
            password_hash=pwd,
            role=UserRole.NODAL_OFFICER,
            ward="Ward 8 - Andheri",
            city="Mumbai",
            state="Maharashtra",
            is_verified=True,
        )
        officer_elec_user = User(
            id=uuid.uuid4(),
            email="nodal@electricity.gov.in",
            phone="9876543222",
            name="Ramesh Gupta",
            password_hash=pwd,
            role=UserRole.NODAL_OFFICER,
            ward="Ward 5 - Bandra",
            city="Mumbai",
            state="Maharashtra",
            is_verified=True,
        )
        supervisor_user = User(
            id=uuid.uuid4(),
            email="supervisor@samadhan.gov.in",
            phone="9876543205",
            name="Vikram Deshmukh",
            password_hash=pwd,
            role=UserRole.SUPERVISOR,
            ward="Ward 12 - Dadar",
            city="Mumbai",
            state="Maharashtra",
            is_verified=True,
        )
        admin_user = User(
            id=uuid.uuid4(),
            email="admin@samadhan.gov.in",
            phone="9876543200",
            name="District Collector",
            password_hash=pwd,
            role=UserRole.ADMIN,
            city="Mumbai",
            state="Maharashtra",
            is_verified=True,
        )

        session.add_all([
            citizen1, citizen2, nodal_roads_user,
            inspector1_roads_user, inspector2_roads_user,
            teamlead1_roads_user, teamlead2_roads_user,
            officer_water_user, officer_elec_user, supervisor_user, admin_user
        ])
        await session.flush()
        print("✓ Created 11 Multi-Role Demo Users")

        # 5. FIELD TEAMS & OFFICERS
        team_roads = Team(
            id=uuid.uuid4(),
            department_id=dept_map["Roads & Transport"].id,
            name="Dadar Quick Response Pothole Squad",
            code="TEAM-ROADS-DDR",
            daily_capacity=15,
            active_tasks=2,
            ward_coverage=["Ward 12 - Dadar"],
            head_officer_id=teamlead1_roads_user.id,
            contact_email="roads.dadar@samadhan.gov.in",
        )
        team_roads_mahim = Team(
            id=uuid.uuid4(),
            department_id=dept_map["Roads & Transport"].id,
            name="Mahim Drain & Resurfacing Squad",
            code="TEAM-ROADS-MHM",
            daily_capacity=12,
            active_tasks=1,
            ward_coverage=["Ward 14 - Mahim"],
            head_officer_id=teamlead2_roads_user.id,
            contact_email="roads.mahim@samadhan.gov.in",
        )
        session.add_all([team_roads, team_roads_mahim])
        await session.flush()

        officer_roads = Officer(
            id=uuid.uuid4(),
            user_id=nodal_roads_user.id,
            department_id=dept_map["Roads & Transport"].id,
            employee_id="NODAL-ROADS-001",
            designation="Nodal Officer (Roads & Transport)",
            officer_role="nodal_officer",
            jurisdiction_wards=["Ward 12 - Dadar", "Ward 14 - Mahim"],
            max_active_complaints=25,
            current_active_count=4,
            total_resolved=89,
            rating=4.7,
        )
        inspector1_roads = Officer(
            id=uuid.uuid4(),
            user_id=inspector1_roads_user.id,
            department_id=dept_map["Roads & Transport"].id,
            employee_id="INSP-ROADS-001",
            designation="Junior Inspection Engineer (Zone A)",
            officer_role="inspection_officer",
            jurisdiction_wards=["Ward 12 - Dadar"],
            max_active_complaints=15,
            current_active_count=2,
            total_resolved=42,
            rating=4.8,
        )
        inspector2_roads = Officer(
            id=uuid.uuid4(),
            user_id=inspector2_roads_user.id,
            department_id=dept_map["Roads & Transport"].id,
            employee_id="INSP-ROADS-002",
            designation="Field Site Inspector (Zone B)",
            officer_role="inspection_officer",
            jurisdiction_wards=["Ward 14 - Mahim"],
            max_active_complaints=15,
            current_active_count=1,
            total_resolved=37,
            rating=4.6,
        )
        teamlead1_roads = Officer(
            id=uuid.uuid4(),
            user_id=teamlead1_roads_user.id,
            department_id=dept_map["Roads & Transport"].id,
            employee_id="TL-ROADS-001",
            designation="Team Lead — Dadar Pothole Squad",
            officer_role="team_lead",
            team_id=team_roads.id,
            jurisdiction_wards=["Ward 12 - Dadar"],
            max_active_complaints=15,
            current_active_count=2,
            total_resolved=58,
            rating=4.7,
        )
        teamlead2_roads = Officer(
            id=uuid.uuid4(),
            user_id=teamlead2_roads_user.id,
            department_id=dept_map["Roads & Transport"].id,
            employee_id="TL-ROADS-002",
            designation="Team Lead — Mahim Resurfacing Squad",
            officer_role="team_lead",
            team_id=team_roads_mahim.id,
            jurisdiction_wards=["Ward 14 - Mahim"],
            max_active_complaints=12,
            current_active_count=1,
            total_resolved=31,
            rating=4.5,
        )
        officer_water = Officer(
            id=uuid.uuid4(),
            user_id=officer_water_user.id,
            department_id=dept_map["Water Supply"].id,
            employee_id="NODAL-WATER-001",
            designation="Nodal Officer (Water Works)",
            officer_role="nodal_officer",
            jurisdiction_wards=["Ward 8 - Andheri", "Ward 9 - Juhu"],
            max_active_complaints=20,
            current_active_count=2,
            total_resolved=64,
            rating=4.5,
        )
        officer_elec = Officer(
            id=uuid.uuid4(),
            user_id=officer_elec_user.id,
            department_id=dept_map["Electricity"].id,
            employee_id="NODAL-ELEC-001",
            designation="Nodal Officer (Electrical)",
            officer_role="nodal_officer",
            jurisdiction_wards=["Ward 5 - Bandra"],
            max_active_complaints=15,
            current_active_count=1,
            total_resolved=112,
            rating=4.8,
        )
        supervisor_roads = Officer(
            id=uuid.uuid4(),
            user_id=supervisor_user.id,
            department_id=dept_map["Roads & Transport"].id,
            employee_id="SUP-ROADS-001",
            designation="Appellate Supervisor (Civic Governance)",
            officer_role="supervisor",
            jurisdiction_wards=["Ward 12 - Dadar", "Ward 14 - Mahim"],
            max_active_complaints=20,
            current_active_count=0,
            total_resolved=15,
            rating=4.9,
        )
        session.add_all([
            officer_roads, inspector1_roads, inspector2_roads,
            teamlead1_roads, teamlead2_roads, officer_water, officer_elec, supervisor_roads
        ])
        await session.flush()

        # Update department heads
        dept_map["Roads & Transport"].head_officer_id = officer_roads.id
        dept_map["Water Supply"].head_officer_id = officer_water.id
        dept_map["Electricity"].head_officer_id = officer_elec.id

        # 6. COMPLAINTS (with GPS coordinates for mobile & heatmap)
        c1 = Complaint(
            id=uuid.uuid4(),
            complaint_number="SS-2026-001001",
            citizen_id=citizen1.id,
            title="Dangerous pothole on Senapati Bapat Marg near station",
            description="Deep crater-like pothole on the southbound lane causing severe traffic disruption and risks to two-wheelers.",
            category="Roads & Transport",
            sub_category="Pothole Repair",
            ai_category="Roads & Transport",
            ai_confidence=0.96,
            ai_summary="High-severity road surface defect requiring immediate asphalt patching.",
            priority=ComplaintPriority.HIGH,
            priority_score=2.35,
            urgency_score=4,
            sentiment_score=-0.65,
            vote_count=14,
            address="Senapati Bapat Marg, Opp. Dadar Western Station, Dadar West",
            ward="Ward 12 - Dadar",
            city="Mumbai",
            state="Maharashtra",
            pincode="400028",
            latitude=19.0178,
            longitude=72.8478,
            location_accuracy=4.2,
            status=ComplaintStatus.IN_PROGRESS,
            department_id=dept_map["Roads & Transport"].id,
            assigned_officer_id=officer_roads.id,
            sla_deadline=now + timedelta(hours=18),
            created_at=now - timedelta(days=2),
            updated_at=now - timedelta(hours=3),
        )

        c2 = Complaint(
            id=uuid.uuid4(),
            complaint_number="SS-2026-001002",
            citizen_id=citizen2.id,
            title="Contaminated muddy drinking water supply in Shivaji Nagar",
            description="Tap water has been brown and emitting foul odor for 48 hours. Multiple children report gastrointestinal issues.",
            category="Water Supply",
            sub_category="Contamination / Quality",
            ai_category="Water Supply",
            ai_confidence=0.98,
            ai_summary="Urgent public health risk regarding municipal drinking water contamination.",
            priority=ComplaintPriority.CRITICAL,
            priority_score=2.82,
            urgency_score=5,
            sentiment_score=-0.89,
            vote_count=28,
            address="Building 4, Shivaji Nagar, Veera Desai Road, Andheri West",
            ward="Ward 8 - Andheri",
            city="Mumbai",
            state="Maharashtra",
            pincode="400058",
            latitude=19.1290,
            longitude=72.8360,
            location_accuracy=3.5,
            status=ComplaintStatus.ASSIGNED,
            department_id=dept_map["Water Supply"].id,
            assigned_officer_id=officer_water.id,
            sla_deadline=now + timedelta(hours=4),
            created_at=now - timedelta(hours=8),
            updated_at=now - timedelta(hours=2),
        )

        c3 = Complaint(
            id=uuid.uuid4(),
            complaint_number="SS-2026-001003",
            citizen_id=citizen1.id,
            title="Non-functional LED street light pole #42",
            description="Street light pole #42 has been completely dark for over two weeks, making the pedestrian crosswalk unsafe at night.",
            category="Electricity",
            sub_category="Street Light",
            ai_category="Electricity",
            ai_confidence=0.92,
            ai_summary="Civic safety hazard due to prolonged streetlight failure.",
            priority=ComplaintPriority.MEDIUM,
            priority_score=1.65,
            urgency_score=2,
            sentiment_score=-0.35,
            vote_count=6,
            address="Hill Road, Near Mehboob Studio, Bandra West",
            ward="Ward 5 - Bandra",
            city="Mumbai",
            state="Maharashtra",
            pincode="400050",
            latitude=19.0544,
            longitude=72.8286,
            location_accuracy=5.0,
            status=ComplaintStatus.RESOLVED,
            department_id=dept_map["Electricity"].id,
            assigned_officer_id=officer_elec.id,
            sla_deadline=now - timedelta(hours=10),
            resolved_at=now - timedelta(hours=12),
            resolution_remarks="Replaced faulty LED fixture and replaced damaged circuit breaker fuse. Tested and verified active.",
            created_at=now - timedelta(days=4),
            updated_at=now - timedelta(hours=12),
        )

        session.add_all([c1, c2, c3])
        await session.flush()
        print("✓ Created 3 Sample Complaints with GPS locations")

        # 7. TIMELINE & MEDIA PROOFS
        t1 = ComplaintTimeline(
            complaint_id=c1.id,
            status_from=None,
            status_to="submitted",
            changed_by=citizen1.id,
            actor_role="citizen",
            notes="Complaint submitted with geotagged photo proof.",
            created_at=c1.created_at,
        )
        t2 = ComplaintTimeline(
            complaint_id=c1.id,
            status_from="submitted",
            status_to="in_progress",
            changed_by=officer_roads_user.id,
            actor_role="officer",
            notes="Inspection completed. Maintenance truck dispatched for hot-mix asphalt patching.",
            created_at=c1.created_at + timedelta(hours=6),
        )
        session.add_all([t1, t2])

        # Ensure synthetic proof image exists on disk (L-12 fix)
        _ensure_demo_proof_file()

        # Proof Media with GPS metadata (matching Mobile App requirement!)
        media1 = ComplaintMedia(
            complaint_id=c1.id,
            media_type=MediaType.PROOF_PHOTO,
            s3_key="proofs/2026/10/pothole_dadar_proof.jpg",
            file_name="pothole_dadar_proof.jpg",
            file_size_bytes=1024 * 750,
            mime_type="image/jpeg",
            latitude=19.0178,
            longitude=72.8478,
            captured_at=c1.created_at,
            device_info="Citizen Mobile App (Android 14 / Expo Camera)",
            has_watermark=True,
            uploaded_by=citizen1.id,
            created_at=c1.created_at,
        )
        session.add(media1)

        # Audit Log
        audit = AuditLog(
            action="complaint_created",
            entity_type="complaint",
            entity_id=str(c1.id),
            actor_id=citizen1.id,
            actor_role="citizen",
            details={"category": "Roads & Transport", "priority": "high", "has_gps_proof": True},
        )
        session.add(audit)

        await session.commit()
        print("\n" + "=" * 55)
        print("🎉 PostgreSQL database seeded successfully with rich demo data!")
        print("=" * 55)
        print("Accounts available:")
        print("  Citizen:        citizen@demo.com / demo123")
        print("  Citizen 2:      priya@demo.com / demo123")
        print("  Nodal Roads:    nodal@roads.gov.in / demo123")
        print("  Inspector 1:    inspector1@roads.gov.in / demo123")
        print("  Inspector 2:    inspector2@roads.gov.in / demo123")
        print("  Team Lead 1:    teamlead1@roads.gov.in / demo123")
        print("  Team Lead 2:    teamlead2@roads.gov.in / demo123")
        print("  Nodal Water:    nodal@water.gov.in / demo123")
        print("  Nodal Elec:     nodal@electricity.gov.in / demo123")
        print("  Supervisor:     supervisor@samadhan.gov.in / demo123")
        print("  Admin:          admin@samadhan.gov.in / demo123")
        print("=" * 55)

async def _run():
    try:
        await seed_data()
    finally:
        await async_engine.dispose()


if __name__ == "__main__":
    asyncio.run(_run())
