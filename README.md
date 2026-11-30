# Hexagon Playground

Android GGUF playground for Snapdragon devices. Kotlin + Jetpack Compose Material 3 blue monochrome UI, llama.cpp through JNI, ARM64 CPU fallback and Qualcomm Hexagon HTP backend packaging.

## Target device
- iQOO Z9x / Snapdragon 6 Gen 1
- Android 9+, arm64-v8a
- GGUF models

## Build
Push to main/master or run Actions → Android APK (CPU + Qualcomm HTP) → Run workflow. Download artifact `hexagon-playground-debug-apk`.

## Status — experimental scaffold
This repository is an initial integration scaffold, not a verified release. CI compilation and APK packaging do not prove HTP execution on the phone. HTP must be validated on-device by successful FastRPC/HTP session initialization and actual layer/tensor offload. A library merely being present is not evidence of NPU inference.

The JNI source may require API adjustments against the exact llama.cpp revision. The first Actions run is the compile gate. Do not describe NPU acceleration as working until device logs confirm it.

## Next work
Streaming token callbacks, model/context settings, proper chat templates/history, explicit backend selector, real offload metrics, on-device HTP smoke test, release signing.
