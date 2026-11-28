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
  calls register and saves worker_id (data/WorkerPrefs.kt). Skipped on
  launch when a worker_id is saved; logout clears it.
- Dashboard: shows Green Zone, earnings and the current task; the
  "Accept Tasks" toggle starts/stops WorkerService. It only observes
  WorkerState (worker/WorkerState.kt), so state survives rotation.

## Background worker (worker/)
- WorkerService: foreground service (type specialUse) that runs the task
  loop with the screen off or the app closed; persistent notification with
  a Stop action; START_STICKY
- Takes tasks only in the Green Zone (charging + WiFi); holds a partial
  wake lock only while in the Green Zone
- Falls back to demo inference when the server has no task

## Backend
- Go (Gin + GORM) + PostgreSQL, separate repo at
  C:\Users\karan\OneDrive\Desktop\depindot (github.com/karandevang/depindot-backend)
- Server address is set in local.properties (not committed):
  depindot.serverUrl=http://<laptop-wifi-ip>:8080/  (default http://10.0.2.2:8080/)
- Debug builds allow cleartext HTTP to any host (src/debug/res/xml)

## API Endpoints
- POST /api/worker/register — register device
- GET  /api/worker/next-task?worker_id=&model_types=image_classification
- POST /api/worker/submit-result — submit result (top label as result_data)

## Known Issues / Active TODOs
- Backend leases tasks (LEASE_TTL_SECONDS, default 60): submit after the
  lease is reaped returns HTTP 409 — the app logs it but still counts earnings
- Earnings hardcoded at $0.08/task, also credited for demo tasks, and
  kept in memory only (reset when the process dies)
- Confidence shows >100%: model outputs raw scores, not probabilities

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