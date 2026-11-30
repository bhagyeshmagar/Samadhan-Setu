# Samadhan Setu (समाधान सेतु)

> **AI-Powered Civic Grievance Redressal & Governance Platform** · Installable PWA · Auto-Geolocation · Native Android (Kotlin + Jetpack Compose) · Trilingual (EN / HI / MR)

An intelligent, governance-first civic complaint management ecosystem that leverages multi-modal AI to assist — never replace — human decision-making. Officers lead; AI suggests.

---

## Overview

**Samadhan Setu** is an enterprise-grade civic grievance redressal and decision-support platform designed for municipal corporations and public administration bodies. It combines an asynchronous workflow state machine, 8-role RBAC, an explainable AI pipeline, an installable Progressive Web App (PWA), automatic GPS acquisition with live geotagged camera capture, and a native Kotlin + Jetpack Compose Android client sharing the exact web design tokens, trilingual dictionaries, and FastAPI backend.

**Core Philosophy:** *AI advises, officers decide.* Every AI-generated prediction (classification, severity, routing, and priority) is transparent, auditable, and overridable by authorized personnel.

---

## System Architecture

```
┌────────────────────────────────────────────────────────────────────────────────┐
│                              CLIENT TIER                                        │
│  ┌────────────────────────────────┐   ┌──────────────────────────────────────┐ │
│  │ Web App + Installable PWA      │   │ Native Android (Kotlin + Compose)    │ │
│  │ (Next.js 16 · React 19)        │   │ (`in.samadhansetu.android`)          │ │
│  │ • Role Workspaces (8 Roles)    │   │ • MVVM · StateFlow · Material 3      │ │
│  │ • Auto-GPS + Reverse Geocode   │   │ • FusedLocationProvider + Geocoder   │ │
│  │ • Live Geotagged Camera        │   │ • FileProvider Watermarked Camera    │ │
│  │ • PWA Install + Offline Banner │   │ • Retrofit 2 + OkHttp + DataStore    │ │
│  │ • Mobile BottomNav (EN/HI/MR)  │   │ • Civic Light & Pitch-Dark Orange    │ │
│  └───────────────┬────────────────┘   └──────────────────┬───────────────────┘ │
└──────────────────┼───────────────────────────────────────┼──────────────────────┘
                   │ Next.js Proxy (/api/*)                │ Bearer JWT (REST)
                   └──────────────────┬────────────────────┘
                                      ▼
┌────────────────────────────────────────────────────────────────────────────────┐
│                       BACKEND (FastAPI • Python 3.11+)                         │
│  ┌──────────────────────┐  ┌──────────────────┐  ┌───────────────────────────┐ │
│  │ Authentication & RBAC│  │ 8-Step Workflow  │  │ Async Repository Layer    │ │
│  │ JWT + Argon2 (8 Roles│  │ State Machine    │  │ (SQLAlchemy 2.0 / asyncpg)│ │
│  └──────────────────────┘  └──────────────────┘  └───────────────────────────┘ │
│  ┌──────────────────────┐  ┌──────────────────┐  ┌───────────────────────────┐ │
│  │ Multi-Dept Router &  │  │ Audit Logger &   │  │ 6-Factor Priority Engine  │ │
│  │ Autonomous SLA Daemon│  │ Notification Svc │  │ & pHash/EXIF Media Guard  │ │
│  └──────────────────────┘  └──────────────────┘  └───────────────────────────┘ │
│  ┌───────────────────────────────────────────────────────────────────────────┐ │
│  │                         AI Intelligence Pipeline                          │ │
│  │ DistilBERT (Zero-Shot) │ SBERT (MiniLM Embeddings) │ YOLOv8n Validation   │ │
│  │ Multi-Modal Fusion     │ Spatial Hotspot Clustering│ Rule-Based Fallback  │ │
│  └───────────────────────────────────────────────────────────────────────────┘ │
└────────────────────────────────────┬───────────────────────────────────────────┘
                                     │
┌────────────────────────────────────┴───────────────────────────────────────────┐
│                         DATABASE & STORAGE LAYER                               │
│  PostgreSQL 16 (ORM + Alembic Migrations) │ Redis (Rate Limiter & JWT Blocklist│
│  Storage: Local Disk (backend/uploads/) or S3-Compatible when S3_BUCKET is set │
└────────────────────────────────────────────────────────────────────────────────┘
```

---

## Key Features

### 1. Progressive Web App (PWA) & Mobile Ergonomics

- **Installable PWA** (`frontend/src/app/manifest.js`, `frontend/src/app/layout.js`): Native Next.js App Router Web Manifest (`display: standalone`, `theme_color: #003580`, `background_color: #000000`) backed by generated PNG & vector icons (`/pwa-192x192.png`, `/pwa-512x512.png`, `/pwa-maskable-512x512.png`, `/apple-touch-icon.png`, `/icon.svg`).
- **One-Tap Chrome Install & iOS Guide** (`frontend/src/hooks/usePWAInstall.js`, `frontend/src/components/PWAInstallButton.jsx`): Captures `beforeinstallprompt` on Android/Desktop Chrome and renders an **Install App** trigger in the Navbar (automatically suppressed once running in standalone mode); shows a concise "Add to Home Screen" modal on iOS Safari.
- **Offline Connectivity Banner** (`frontend/src/hooks/useOnlineStatus.js`, `frontend/src/components/OfflineIndicator.jsx`): Monitors `navigator.onLine` and surfaces a localized toast banner whenever connectivity drops.
- **Role-Aware Mobile Bottom Navigation** (`frontend/src/components/MobileBottomNav.jsx`): Responsive mobile navigation bar inside the thumb zone tailored to guests and all 8 platform roles.

### 2. Auto-Geolocation, Live Geotagged Camera & Browser Permissions

- **Auto-Geolocation State Machine** (`frontend/src/hooks/useGeolocation.js`, `frontend/src/app/citizen/lodge/page.js`):
  - State machine: `idle` → `requesting` → `locked` | `denied` | `error` | `cleared`.
  - Automatically requests location on opening **Lodge Grievance**, reverse-geocodes readable address and ward hints via OpenStreetMap Nominatim, preserves captured `latitude`/`longitude` even if the user edits manual address text, and attempts a bounded last-chance GPS lock right before dispatching `POST /api/complaints/` — without ever blocking manual address submission if permission is denied or unavailable.
- **Live Geotagged Camera Capture** (`frontend/src/components/GeotaggedCameraCapture.jsx`):
  - Captures live camera photos via `navigator.mediaDevices.getUserMedia` (rear camera default with rear-camera `<input capture="environment">` fallback when `getUserMedia` is unavailable) — gallery uploads are disallowed on Citizen Lodge to ensure authentic on-site evidence.
  - Burns a high-contrast `SAMADHAN SETU · LIVE GEOTAGGED EVIDENCE` footer strip onto the captured JPEG canvas containing live GPS coordinates, accuracy (`±m`), and capture timestamp.
- **Permissions Policy & Security Headers** (`frontend/next.config.mjs`): Configures `Permissions-Policy: camera=(self), microphone=(), geolocation=(self)` alongside `X-Content-Type-Options`, `X-XSS-Protection`, and `Referrer-Policy` so the live camera and geolocation APIs operate cleanly in browser and PWA contexts.

### 3. Native Android App (Kotlin + Jetpack Compose + Material 3)

- **Package & Module** (`android/`, application ID `in.samadhansetu.android`): MVVM architecture powered by Kotlin 2.0, Jetpack Compose BOM `2024.10.01`, Material 3, Navigation Compose, Coroutines/StateFlow, Retrofit 2.11, OkHttp, Coil 2.7, Jetpack DataStore, ExifInterface, and Google Play Services `FusedLocationProviderClient`.
- **Dual-Theme & Trilingual Parity**: Synchronizes 1:1 with the web CSS design tokens in `frontend/src/app/globals.css` — **Civic Light** (`#F5F7FA` canvas, `#003580` navy, `#FF9933` saffron, `#138808` India green) and **Pitch-Dark Orange** (`#000000` OLED canvas, `#110F0D` card, `#FF9442` luminous saffron-orange accent, `#F5ECE4` warm text) — paired with instant in-app switching across **English (`en`)**, **Hindi (`hi`)**, and **Marathi (`mr`)**.
- **Native GPS & Geotagged Camera Capture** (`LocationViewModel.kt`, `ImageGeotagHelper.kt`, `CommonComponents.kt`): Automatically acquires `FusedLocationProviderClient` GPS coordinates + Android `Geocoder` reverse-geocode hints, captures in-app photos via AndroidX `FileProvider` (`${applicationId}.fileprovider`), corrects EXIF orientation, and burns the live GPS watermark banner onto uploaded JPEGs.
- **Configurable API Server**: Defaults to `BuildConfig.DEFAULT_API_BASE_URL` and includes an expandable Server Endpoint configurator on `LoginScreen` and `SettingsScreen` (with `10.0.2.2:8000` emulator preset and `/health` connection check). Debug builds permit local LAN/emulator HTTP in `src/debug/res/xml/network_security_config.xml` while release builds enforce TLS.
- **All 8 Roles Supported**: Role-adaptive `RoleBottomBar` and workspaces covering `citizen` (Lodge, My Cases + Timeline/Rating/Appeal, Community Feed + Upvote), `nodal_officer` & `officer` (Nodal Governance Desk / Department Queue), `inspection_officer` (Field Inspection & Post-Repair Verification with live geotagged photos), `team_lead` (Mobilize Work + Resolution ATR & Proof Upload), `supervisor` (Appellate & Escalation Desk), and `admin` / `super_admin` (Executive KPIs, System Issues, Departments & Officers Directory).

### 4. Citizen, Officer & Administrative Workflows

- **Citizen Portal**: Streamlined grievance lodging with live AI classification/similarity preview, transparent status lifecycle tracking, 1–5 star resolution rating with multi-tier L1/L2 appeals, and public community feed with upvoting.
- **8-Step Multi-Role Departmental Workflow**: Nodal triage & assignment → Inspector site inspection with geotagged proof → Inspection review → Field team dispatch & remediation (`action_taken_report`) → Post-repair verification inspection → Nodal closure → Citizen feedback/appellate adjudication.
- **Admin Oversight**: Executive KPIs, spatial GIS map data (`/api/analytics/map-data`), ward hotspot clustering, Officer & Department CRUD, category mappings, SLA rules, autonomous SLA escalation daemon, and tamper-evident audit logs.

### 5. AI Intelligence Layer

- **Zero-Shot Categorization (DistilBERT)** (`distilbert_classifier.py`): Classifies unstructured grievance text into civic categories with rule-based fallback (`classifier.py`).
- **Semantic Duplicate Radar (SBERT)** (`sbert_engine.py`): Sentence-transformer embeddings (`all-MiniLM-L6-v2`) detect similar grievances to prevent duplicate dispatch.
- **Visual Evidence Inspection (YOLOv8n)** (`yolo_validator.py`): Contextual object inspection on evidence images.
- **Multi-Modal Severity Fusion** (`fusion.py`) & **6-Factor Priority Calculator** (`priority.py`):
  $$\text{Score} = 0.30U + 0.30S + 0.15C + 0.10R + 0.10L + 0.05H$$
  *(Urgency, Severity, Bounded Crowd Impact, SLA Risk, Location Criticality, History).*

### 6. Security & Reliability Standards

- **8-Role RBAC** (`backend/app/models/orm/enums.py`): `citizen`, `officer`, `nodal_officer`, `inspection_officer`, `team_lead`, `supervisor`, `admin`, `super_admin`.
- **Argon2 Password Hashing**: Passlib + `argon2-cffi` async hashing so password verification never blocks the event loop.
- **JWT Blocklist & Rate Limiting**: Redis-backed sliding-window rate limiter and server-side token revocation on `/api/auth/logout`.
- **Forensic & Media Hygiene**: Magic-byte validation, EXIF metadata extraction and stripping, perceptual hash (pHash) deduplication, authenticated `/api/media/{media_ref}` streaming, and before/after forensic photo verification on officer resolution proof.
- **DPDP Act Compliance**: Data export (`/api/complaints/dpdp/export`) and erasure logging (`/api/complaints/dpdp/erasure-request`).

---

## Technology Stack

| Layer | Technology | Details |
| --- | --- | --- |
| **Web & PWA** | **Next.js 16** + **React 19** + **Tailwind CSS v4** | App Router, Web Manifest, `Permissions-Policy` camera/GPS headers, dual theme |
| **Web Maps & Visuals** | **Leaflet / React-Leaflet**, **Recharts**, **Lucide React** | Interactive GIS issue maps, analytics charts, iconography |
| **Web Auth** | **Firebase Auth** + **FastAPI JWT** | Role-guarded Next.js routes (`roleRouting.js`, `withRoleGuard.jsx`) |
| **Native Android** | **Kotlin 2.0**, **Jetpack Compose**, **Material 3** | MVVM (`StateFlow`), Navigation Compose, DataStore, ExifInterface |
| **Android Net & Geo** | **Retrofit 2.11**, **OkHttp 4**, **Coil 2.7**, **Play Services Location** | Bearer JWT interceptor, authenticated Coil media URLs, `FusedLocationProviderClient` |
| **Backend API** | **FastAPI** (Python 3.11+) | Async ASGI API with OpenAPI/Swagger (`/docs`) & `/health` check |
| **Database & Migrations** | **PostgreSQL 16**, **SQLAlchemy 2.0** (`asyncpg`), **Alembic** | Async ORM, repositories, versioned schema migrations |
| **Cache & Security** | **Redis 7**, **PyJWT**, **Passlib/Argon2** | Token revocation, rate limiting, tamper-evident audit hash chain |
| **AI / ML** | **Transformers**, **Sentence-Transformers**, **PyTorch**, **Ultralytics YOLOv8** | DistilBERT zero-shot, SBERT similarity, YOLOv8n inspection |
| **CI** | **GitHub Actions** | Ruff (`E,F,W`), Alembic migrations, seed script, Pytest async integration suite |

---

## Project Structure

```
Samadhan-Setu/
├── android/                                   # Native Android (Kotlin + Jetpack Compose)
│   ├── app/
│   │   ├── build.gradle.kts                   # App config (applicationId in.samadhansetu.android)
│   │   └── src/
│   │       ├── debug/res/xml/network_security_config.xml
│   │       └── main/
│   │           ├── AndroidManifest.xml        # INTERNET, CAMERA, FINE/COARSE_LOCATION, FileProvider
│   │           ├── java/in/samadhansetu/android/
│   │           │   ├── MainActivity.kt        # Edge-to-edge Compose shell, network observer, 401 guard
│   │           │   ├── data/
│   │           │   │   ├── api/               # ApiService, RetrofitClient, ApiErrorParser
│   │           │   │   ├── model/Models.kt    # Shared FastAPI request/response models + AppRoles
│   │           │   │   └── prefs/AppPreferences.kt  # DataStore (JWT, role, theme, lang, baseUrl)
│   │           │   ├── ui/
│   │           │   │   ├── components/        # CivicBridgeEmblem, GpsStatusStrip, GeotaggedCamera, RoleBottomBar
│   │           │   │   ├── i18n/Strings.kt    # Runtime EN / HI / MR strings
│   │           │   │   ├── nav/               # Screen & AppNavGraph (all 8 roles)
│   │           │   │   ├── screens/
│   │           │   │   │   ├── auth/          # LoginScreen (Sign In / Register / URL config)
│   │           │   │   │   ├── citizen/       # LodgeGrievance, MyComplaints, ComplaintDetail, CommunityFeed
│   │           │   │   │   ├── workflow/      # NodalQueue, InspectorWorkspace, TeamWorkspace, SupervisorWorkspace
│   │           │   │   │   ├── admin/         # AdminDashboard, AdminComplaints, AdminDirectory
│   │           │   │   │   └── common/        # NotificationsScreen, SettingsScreen
│   │           │   │   ├── theme/             # Color.kt (Civic Light & Pitch-Dark Orange), Type.kt, Theme.kt
│   │           │   │   └── viewmodels/        # AuthViewModel, LocationViewModel, ComplaintViewModel, RoleWorkspacesViewModel
│   │           │   └── util/ImageGeotagHelper.kt    # EXIF rotation + JPEG GPS watermark stamping
│   │           └── res/                       # Mipmap icons, adaptive icons, strings (EN/HI/MR), file_paths
│   ├── build.gradle.kts
│   ├── settings.gradle.kts
│   └── gradle/libs.versions.toml              # Gradle version catalog
├── backend/
│   ├── alembic/                               # Alembic migration scripts
│   ├── app/
│   │   ├── ai/                                # classifier, distilbert_classifier, sbert_engine, yolo_validator, fusion, priority
│   │   ├── models/orm/                        # SQLAlchemy 2.0 models (complaint, user, officer, team, department, audit, ai, enums)
│   │   ├── repositories/                      # complaint_repo, department_repo, user_repo
│   │   ├── routers/                           # auth, citizens, departments, workflow, admin, assignments, analytics, ai_insights, notifications, media
│   │   ├── schemas/                           # Pydantic v2 schemas
│   │   ├── services/                          # ai_bridge, complaint_access, complaint_clustering, media_service, notification_service, rate_limiter, sla_daemon, state_machine, storage, task_router
│   │   ├── auth.py                            # JWT, Argon2/bcrypt helpers, RBAC dependencies
│   │   ├── config.py                          # Environment validation
│   │   └── main.py                            # FastAPI initialization, security headers, lifespan
│   ├── tests/                                 # Pytest async integration & security suites
│   ├── seed_postgres.py                       # Seed municipal departments, categories & SLA rules
│   ├── alembic.ini
│   └── requirements.txt
├── frontend/
│   ├── public/                                # pwa-192x192.png, pwa-512x512.png, pwa-maskable-512x512.png, apple-touch-icon.png, icon.svg
│   ├── src/
│   │   ├── app/
│   │   │   ├── manifest.js                    # Next.js PWA manifest
│   │   │   ├── layout.js                      # Viewport/PWA metadata, OfflineIndicator, MobileBottomNav
│   │   │   ├── globals.css                    # Civic Light & Pitch-Dark Orange design tokens
│   │   │   ├── citizen/                       # lodge, track, community
│   │   │   ├── nodal-dashboard/, inspection-dashboard/, team-dashboard/, supervisor/, department/
│   │   │   ├── admin/                         # oversight, analytics, officers, departments, map
│   │   │   └── login/, notifications/
│   │   ├── components/                        # Navbar, PWAInstallButton, MobileBottomNav, OfflineIndicator, GeotaggedCameraCapture, etc.
│   │   ├── hooks/                             # useGeolocation, usePWAInstall, useOnlineStatus, useAIServices
│   │   └── lib/                               # api.js, auth.js, i18n.js (EN/HI/MR), roleRouting.js, theme.js, *.test.js
│   ├── next.config.mjs                        # Workspace roots + Permissions-Policy headers
│   └── package.json
├── package.json                               # npm workspace root (workspaces: ["frontend"])
├── Dockerfile
├── docker-compose.yml
└── README.md
```

---

## API Overview

### Authentication (`/api/auth`)
| Method | Endpoint | Description |
| --- | --- | --- |
| `POST` | `/api/auth/register` | Register a citizen account and return JWT |
| `POST` | `/api/auth/login` | Authenticate via OAuth2 form and return JWT + cookie |
| `POST` | `/api/auth/login/json` | Authenticate via JSON body (used by Web & Android clients) |
| `POST` | `/api/auth/logout` | Revoke active JWT via Redis blocklist and clear cookie |
| `GET` | `/api/auth/me` | Fetch active user profile and role |

### Citizens (`/api/complaints`)
| Method | Endpoint | Description |
| --- | --- | --- |
| `POST` | `/api/complaints/` | Submit grievance with `location`, optional `latitude`/`longitude`, `ward`, `is_public` |
| `GET` | `/api/complaints/preview-ai` | Preview AI category, priority, and confidence from description |
| `GET` | `/api/complaints/check-similar` | Semantic duplicate check against public complaints |
| `GET` | `/api/complaints/my` | Retrieve complaints submitted by authenticated citizen |
| `GET` | `/api/complaints/public/feed` | Public community grievance feed (strictly PII-stripped) |
| `GET` | `/api/complaints/{id}` | Role-scoped complaint detail, media URLs, and timeline |
| `POST` | `/api/complaints/{id}/upload-images` | Upload evidence photos (EXIF stripped, pHash dedup) |
| `POST` | `/api/complaints/{id}/upvote` | Upvote a public grievance |
| `POST` | `/api/complaints/{id}/feedback` | Submit 1–5 star rating & close resolved grievance (or trigger appeal) |
| `POST` | `/api/complaints/{id}/appeal` | File formal Level 1 or Level 2 appeal |

### Department & Multi-Role Workflow (`/api/department`, `/api/workflow`)
| Method | Endpoint | Description |
| --- | --- | --- |
| `GET` | `/api/department/complaints` | Department-scoped complaints queue |
| `PUT` | `/api/department/complaints/{id}/status` | Transition complaint status via workflow state machine |
| `POST` | `/api/department/complaints/{id}/adjudicate-appeal` | Supervisor/Admin appellate adjudication (`reopen_rework` / `final_close`) |
| `GET` | `/api/department/dashboard/metrics` | Officer task desk counts |
| `GET` | `/api/workflow/nodal/dashboard` | Nodal queue with available inspectors and field teams |
| `POST` | `/api/workflow/nodal/complaints/{id}/assign-inspector` | Assign inspection officer (with optional SLA priority) |
| `POST` | `/api/workflow/nodal/complaints/{id}/review-inspection` | Approve / return for rework / reassign inspection |
| `POST` | `/api/workflow/nodal/complaints/{id}/assign-team` | Dispatch field team for remediation |
| `POST` | `/api/workflow/nodal/complaints/{id}/assign-verifier` | Assign post-repair verification inspector |
| `POST` | `/api/workflow/nodal/complaints/{id}/final-decision` | Final Nodal sign-off (`approve` / `rework_team` / `reassign_team` / `reverify`) |
| `GET` | `/api/workflow/inspector/dashboard` | Role-isolated inspections and verifications assigned to inspector |
| `POST` | `/api/workflow/inspector/complaints/{id}/submit-inspection` | Submit GPS-verified initial site inspection photos & notes |
| `POST` | `/api/workflow/inspector/complaints/{id}/submit-verification` | Submit GPS-verified post-repair verification verdict & photos |
| `GET` | `/api/workflow/team/dashboard` | Team-isolated work orders |
| `POST` | `/api/workflow/team/complaints/{id}/start-work` | Mark work order in progress |
| `POST` | `/api/workflow/team/complaints/{id}/submit-resolution` | Submit resolution proof photos, ATR notes & GPS |

### Admin, Notifications & AI (`/api/admin`, `/api/notifications`, `/api/ai`)
| Method | Endpoint | Description |
| --- | --- | --- |
| `GET` | `/api/admin/stats` & `/api/admin/stats/summary` | City-wide status/category counts and resolution rate KPIs |
| `GET` | `/api/admin/complaints` | System-wide filterable complaints list |
| `GET/POST/PUT/DELETE` | `/api/admin/officers` & `/api/admin/departments` | Officer & Department CRUD management |
| `GET` / `POST` | `/api/notifications`, `/api/notifications/{id}/read`, `/api/notifications/read-all` | Notification inbox and read state |
| `GET` | `/api/ai/complaint/{id}/summary`, `/api/ai/admin/model-health`, `/api/ai/admin/hotspots` | Explainable AI insights and hotspot telemetry |

---

## Installation & Setup

### Prerequisites

- **Python 3.11+**
- **Node.js 18+** & **npm 9+**
- **PostgreSQL 16**
- **Redis 7** *(optional in dev; recommended for rate limiting & JWT revocation)*
- *(Android)* **Android Studio** + **JDK 17+**

---

### Backend Setup

1. **Create and activate a virtual environment inside `backend/`:**
   ```bash
   cd backend
   python -m venv venv
   # Windows:
   venv\Scripts\activate
   # Linux / macOS:
   source venv/bin/activate
   ```

2. **Install dependencies:**
   ```bash
   pip install -r requirements.txt
   ```

3. **Configure environment variables** in `backend/.env`:
   ```env
   DATABASE_URL=postgresql+asyncpg://postgres:password@localhost:5432/samadhan_setu
   SYNC_DATABASE_URL=postgresql+psycopg2://postgres:password@localhost:5432/samadhan_setu
   SECRET_KEY=your-secure-random-secret-key-at-least-32-chars
   ACCESS_TOKEN_EXPIRE_MINUTES=1440
   ENVIRONMENT=development
   ALLOW_INSECURE_DEV=1
   REDIS_URL=redis://localhost:6379/0
   ```

4. **Run database migrations and seed defaults:**
   ```bash
   alembic upgrade head
   python seed_postgres.py
   ```

5. **Start the FastAPI server:**
   ```bash
   # Windows (also avoids venv script shim policies if uvicorn.exe is restricted):
   venv\Scripts\python.exe -m uvicorn app.main:app --reload --host 0.0.0.0 --port 8000
   # Linux / macOS:
   uvicorn app.main:app --reload --host 0.0.0.0 --port 8000
   ```
   Swagger Docs: `http://127.0.0.1:8000/docs` · Health Check: `http://127.0.0.1:8000/health`

---

### Frontend Setup (npm Workspace Root)

> **Important**: The repository uses an **npm workspace** rooted at `Samadhan-Setu/` (`workspaces: ["frontend"]`). Install dependencies and run workspace scripts from the repository root (`Samadhan-Setu/`).

1. **Install dependencies from the workspace root:**
   ```bash
   # From Samadhan-Setu/
   npm install
   ```

2. **Configure environment variables** in `frontend/.env.local`:
   ```env
   NEXT_PUBLIC_API_URL=http://127.0.0.1:8000
   NEXT_PUBLIC_FIREBASE_API_KEY=your-firebase-api-key
   NEXT_PUBLIC_FIREBASE_AUTH_DOMAIN=your-project.firebaseapp.com
   NEXT_PUBLIC_FIREBASE_PROJECT_ID=your-project-id
   ```

3. **Run the development server & production build (from workspace root):**
   ```bash
   npm run dev
   npm run build
   ```
   Web App & PWA: `http://localhost:3000` (Manifest served at `/manifest.webmanifest`).

---

### Native Android Setup

1. Open `android/` in **Android Studio**.
2. Sync Gradle (`android/gradle/libs.versions.toml` targets `compileSdk = 35`, `minSdk = 26`, JDK 17).
3. Launch on an emulator or device and configure the backend endpoint right on the **Sign In** screen (`Server Endpoint Config`):
   - **Android Emulator** pointing at your host machine: `http://10.0.2.2:8000`
   - **Physical device on same LAN**: `http://<host-LAN-IP>:8000` (supported in `debug` builds via `src/debug/res/xml/network_security_config.xml`)
   - **Cloud deployment**: defaults to `BuildConfig.DEFAULT_API_BASE_URL` in `android/app/build.gradle.kts`
4. Grant **Location** (`ACCESS_FINE_LOCATION`) and **Camera** (`CAMERA`) runtime permissions when prompted to test auto-GPS locking and watermarked photo capture.

---

## Docker Deployment

```bash
docker compose up -d --build
```

Launches PostgreSQL 16, Redis 7, and FastAPI (`uvicorn app.main:app --host 0.0.0.0 --port 8000 --workers 4`) on port `8000`.

---

## Verification & Automated Checks

```bash
# Backend lint (same check as GitHub Actions CI)
backend/venv/Scripts/python.exe -m ruff check backend/app --select E,F,W --ignore E501

# Backend pytest suite (requires TEST_DATABASE_URL pointing to a dedicated test PostgreSQL database)
cd backend
python -m pytest -v

# Frontend unit tests, lint, and production build (run build from workspace root)
node --test frontend/src/lib/*.test.js
npm run lint
npm run build
```

---

## License

This project is developed for civic governance enhancement and public service grievance redressal.
