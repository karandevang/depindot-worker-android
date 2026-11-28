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
- Registration: generates DPN-XXXXXXXXX device ID, stores worker_id 
  in SharedPreferences
- Dashboard: monitors battery/WiFi, shows earnings, runs task loop

## API Endpoints (backend at http://10.0.2.2:8080 for emulator)
- POST /api/worker/register — register device
- GET  /api/worker/next-task — fetch next task
- POST /api/worker/submit-result — submit result

## Known Issues / Active TODOs
- Task fetching is commented out — currently simulated with delays
- Hardcoded emulator IP in RetrofitClient.kt (needs updating for 
  real devices)
- No ViewModel — state in remember/mutableStateOf (rotation issues)
- Earnings hardcoded at $0.08/task with static percentage changes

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