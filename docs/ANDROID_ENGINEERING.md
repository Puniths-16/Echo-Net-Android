# ECHO-NET Android Engineering Guide

## 1. Platform

ECHO-NET is a native Android application.

The current technology direction is:

- Kotlin.
- Jetpack Compose.
- Material 3.
- Hilt.
- Room.
- Kotlin Coroutines and Flow.
- Android Bluetooth APIs.
- Android Wi-Fi Direct APIs where supported.

Do not rewrite the application into Flutter without explicit approval.

Do not assume that the older Go backend proposal is still the selected application architecture.

## 2. Repository inspection

Before modifying Android code, inspect:

- Repository directory tree.
- `settings.gradle` or `settings.gradle.kts`.
- Root and app Gradle files.
- Version catalog, if present.
- Android manifest.
- Package namespace.
- Application entry point.
- Navigation.
- Hilt setup.
- Room database.
- Entities and DAOs.
- Repositories.
- ViewModels.
- Networking classes.
- Native libraries.
- Existing tests.

The exact structure must be documented in `SOURCE_CODE_RECONCILIATION.md`.

## 3. Kotlin conventions

- Follow the existing package structure.
- Prefer clear typed models over loosely structured maps.
- Keep functions focused.
- Avoid blocking the main thread.
- Use structured concurrency.
- Handle cancellation correctly.
- Avoid hidden global state.
- Do not swallow exceptions silently.
- Keep platform-specific code behind appropriate interfaces when useful.

Do not create duplicate classes with different names for behavior that already exists.

## 4. Compose conventions

- Keep composables focused on rendering and user interaction.
- Use ViewModels or established project state holders for business logic.
- Collect Flow with lifecycle-aware APIs.
- Avoid performing database or network work directly during composition.
- Use stable keys for lists.
- Render loading, unavailable, error, and empty states explicitly.
- Ensure user-visible state matches the real domain state.

## 5. Hilt and dependency injection

Inspect the current Hilt graph before adding a dependency.

Avoid duplicate bindings and unnecessary singleton scope.

Native AI loading must not happen just because a dependency is instantiated at application startup.

Optional services must expose availability and failure state safely.

## 6. Room

- Use Room for durable structured application data.
- Inspect existing schema and migration history before changes.
- Avoid destructive migrations.
- Preserve message and SOS history.
- Keep DAO responsibilities focused.
- Expose persisted state through repositories.
- Test migrations and recovery behavior.

## 7. Coroutines and Flow

Use coroutines for asynchronous operations.

Use lifecycle-aware collection for UI state.

Use appropriate dispatchers for database, file, cryptographic, and inference work.

Do not launch unbounded retry or polling loops.

Network events must be cancellable and recoverable.

## 8. Bluetooth and Wi-Fi

Radio behavior depends on Android version, permission state, device hardware, and manufacturer behavior.

Do not assume every phone supports the same BLE and Wi-Fi Direct functionality.

Permission denial and radio unavailability must not crash the application.

Separate discovery, connection, authentication, route availability, and delivery.

## 9. Background operation

Android background execution is restricted.

Inspect current target SDK and operating-system requirements before adding a foreground service or background worker.

Do not promise uninterrupted background relaying on every device.

Use the appropriate service model and communicate limitations.

## 10. Native inference integration

### 10.1 Prototype Model and Runtime

- **Selected Prototype Model:** Qwen3-0.6B (GGUF, Q4_K_M quantization, ~484 MB file size, Apache 2.0).
- **Target Runtime:** `llama.cpp` is the designated compatible native runtime for GGUF execution.
- **Repository Inspection:** Before proposing runtime or dependency changes, inspect the existing Android AI inference implementation. While `InferenceBackend` and `ModelLoader` exist as abstract Kotlin interface declarations in `com.echonet.app.data.local.ai` (with an initial unverified MediaPipe `.task` implementation in `LlmInferenceService`), adapting them for `llama.cpp` and GGUF execution is currently a proposed architectural interface, not an existing verified implementation. No `llama.cpp` wrapper, JNI bridge, or GGUF loader currently exists in the repository.
- Do not replace an existing working runtime or introduce an alternative framework without clear evidence that it is necessary.

### 10.2 Resource Constraints and Execution Safety

- **File Size vs. RAM:** Strictly distinguish the ~484 MB artifact size on disk from actual runtime RAM consumption (weights + KV cache + context buffers).
- **Bounded Context:** Configure bounded context limits (approximately 4096 tokens) and short, configurable output limits to prevent native heap exhaustion.
- **Inference Mode:** Prefer non-thinking inference mode for ordinary interactions to reduce unnecessary CPU cycles, memory pressure, and thermal throttling. Enforcing non-thinking mode with `llama.cpp` requires configuring an appropriate chat template; do not assume the Transformers `enable_thinking=False` setting works directly in `llama.cpp`.
- **Simplicity:** No separate AI router model, no multiple simultaneous LLMs, and no mixture-of-experts (MoE) models in the prototype.
- **Lazy Initialization:** Load native inference lazily or through a controlled initialization boundary; do not load weights during application startup or when navigating unrelated screens.
- **Failure Isolation:** A missing or incompatible native AI library, ABI mismatch, or model load failure must never crash app startup or block access to deterministic emergency protocols, local persistence, or mesh networking.
- **Native ABI Compatibility:** Native Android ABI compatibility requires build verification. Do not claim target ABIs (such as `arm64-v8a`, `armeabi-v7a`, or `x86_64`) are supported without build and device evidence. The repository currently contains no compiled `.so` libraries or C++ CMake/NDK build scripts in `app/src/main/jniLibs` or `app/src/main/cpp`. Actual ABI support and 16 KB page-size compliance for Android 15+ must be verified through real builds.

## 11. Permissions

Determine exact permissions from:

- Current target SDK.
- Bluetooth use.
- Wi-Fi Direct use.
- Camera/microphone recording.
- Location use.
- Foreground services.
- Notifications.
- Background operation.

Do not blindly copy an old permission list.

Explain permissions clearly and handle denial or revocation.

## 12. Build and verification

Use the repository's Gradle wrapper.

Common commands, if supported:

```bash
./gradlew tasks
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

Use the corresponding `.bat` wrapper on Windows.

Record actual command output. Never claim a successful build without running it.

## 13. Engineering change requirements

For each change:

1. Inspect relevant existing files.
2. Inspect callers and tests.
3. Identify the smallest safe modification.
4. Preserve existing behavior.
5. Add tests.
6. Run tests and build.
7. Review the diff.
8. Report changed files and limitations.
9. Update documentation when needed.