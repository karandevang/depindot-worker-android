# DepinDot Android Worker App

Kotlin + Jetpack Compose Android app that turns idle devices into 
distributed AI inference workers. Users earn money by processing AI 
tasks from a backend server while their device is charging and on WiFi.

## Tech Stack
- Kotlin + Jetpack Compose (NO XML layouts — strictly Compose only)
- Retrofit 2 + OkHttp3 for networking
- Coroutines for async task processing
- Material Design 3, dark neumorphic theme
- Neon green #00FF41 on black color scheme
- minSdk = 26, compileSdk = 34
- TensorFlow Lite for on-device AI inference

## Current Screens
- Registration: DPN-XXXXXXXXX device ID generated once per install;
  data/WorkerAuth.kt registers and saves worker_id + worker_token
  (data/WorkerPrefs.kt). Skipped on launch when a worker_id is saved.
  Logout keeps the token so registering again returns the same worker.

## Auth
- Every worker call sends "Authorization: Bearer <worker_token>" (dpw_…),
  added by RetrofitClient's interceptor; DepinDotApp loads the token at
  process start so service restarts are authenticated too
- Installs from before tokens upgrade automatically (WorkerAuth.ensureToken)
- 401 → service clears credentials and stops with a notification;
  403 (worker flagged for bad results) → service stops with a notification
- Dashboard: shows Green Zone, earnings and the current task; the
  "Accept Tasks" toggle starts/stops WorkerService. It only observes
  WorkerState (worker/WorkerState.kt), so state survives rotation.

## Background worker (worker/)
- WorkerService: foreground service (type specialUse) that runs the task
  loop with the screen off or the app closed; persistent notification with
  a Stop action; START_STICKY
- Takes tasks only in the Green Zone (charging + WiFi); holds a partial
  wake lock only while in the Green Zone
- Fetches the next task immediately after each submit; when the queue is
  empty or the server is unreachable it backs off 2s → 30s (no demo inference)
- Undecodable task images are skipped, never answered with a guess

## Inference
- InferenceEngine scores all classes; inference/Scores.kt applies softmax
  (the bundled model outputs logits) and keeps the top 3
- result_data sent to the backend is JSON:
  {"label":"…","confidence":0.41,"top":[{"label":"…","score":0.41},…]}

## Earnings
- Server-side ledger only: each result stores reward_micros
  (WORKER_REWARD_PER_TASK, default $0.08), paid only once verified correct
  (majority of 3 phones agree, or a canary's known answer matches).
  The app shows earned, pending verification and not-paid counts from
  submit-result and GET /api/worker/:id/stats
- Use formatUsd() for money so sub-cent rewards don't show as $0.00

## Testing
- Unit tests: run Gradle with Android Studio's JDK 21 — Gradle 8.11 fails
  on JDK 24 with "Type T not present":
  JAVA_HOME="C:/Program Files/Android/Android Studio/jbr" ./gradlew testDebugUnitTest

## Backend
- Go (Gin + GORM) + PostgreSQL, separate repo at
  C:\Users\karan\OneDrive\Desktop\depindot (github.com/karandevang/depindot-backend)
- Server address is set in local.properties (not committed):
  depindot.serverUrl=http://<laptop-wifi-ip>:8080/  (default http://10.0.2.2:8080/)
- Debug builds allow cleartext HTTP to any host (src/debug/res/xml)

## API Endpoints
- POST /api/worker/register — register device; returns worker_token once
  (re-registering an existing device needs its current token, else 409)
- GET  /api/worker/next-task?model_types=image_classification  (token)
- POST /api/worker/submit-result — result JSON; returns verification
  status and earnings (token)
- GET  /api/worker/:id/stats — own stats + earnings only (token)
- /api/tasks… — customer API key (dpk_…), created with
  `go run ./cmd/admin create-customer -name NAME` in the backend repo
- Canaries: `go run ./cmd/admin add-canary -image FILE -answer LABEL`;
  served at CANARY_RATE (default 10%)

## Known Issues / Active TODOs
- No rate limiting yet (registration in particular)
- Token is in plain SharedPreferences (app-private); allowBackup=true
  means a device-to-device transfer can copy it — consider excluding it
- No user accounts: losing the token (clearing app data) loses the worker
- Backend leases tasks (LEASE_TTL_SECONDS, default 60): a submit after the
  lease is reaped gets HTTP 409 and is not paid
- Bad task images are skipped but not reported, so they get retried by
  other workers until someone reports them

## Supported Task Types (inference)
- image_classification (MobileNetV3 Small via TFLite)
- text_classification (hate speech / spam detection)
- audio (speech-to-text — future)
- embeddings (future)

## Key Rules
- Never use XML layouts
- Always use coroutines for inference (never block UI thread)
- Keep neon green #00FF41 color scheme throughout
- All inference runs through InferenceEngine.kt
- Target real physical devices, not just emulator

## Business Context
- DepinDot routes lightweight AI tasks to idle Android phones
- Phone owners earn cash (not crypto)
- 10% transaction fee business model
- Targets early-stage AI startups who can't afford AWS/Google Cloud
- Competitors (io.net, Gensyn, Akash) require crypto + server GPUs
- Our edge: cash payments, Android phones, one API call to integrate