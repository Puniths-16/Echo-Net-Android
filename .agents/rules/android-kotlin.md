---
trigger: glob
globs: "**/*.kt, **/*.kts, **/AndroidManifest.xml"
description: "Apply when inspecting or changing Kotlin, Gradle, Android manifests, Compose, Hilt, Room, Android services, permissions, or lifecycle behavior."
---

# Android and Kotlin Rules

1. Preserve the existing native Android architecture.
2. Inspect package structure, dependencies, callers, and tests before changing code.
3. Use Kotlin conventions already present in the repository.
4. Keep Compose UI focused on rendering and interaction.
5. Put business logic in the established domain/service/ViewModel layers.
6. Do not access Room directly from composables.
7. Use lifecycle-aware Flow collection.
8. Avoid blocking the main thread.
9. Use structured concurrency and handle cancellation.
10. Avoid unbounded coroutine loops and retries.
11. Inspect Hilt bindings before creating new services or scopes.
12. Do not load optional native AI libraries during unrelated application startup.
13. Preserve Room data and add safe migrations where required.
14. Inspect Android SDK and target SDK before changing permissions.
15. Do not assume BLE or Wi-Fi Direct behavior is identical across devices.
16. Handle unavailable radios, permissions, and process lifecycle.
17. Run relevant Gradle tests and builds.
18. Report actual changed files and test results.
19. Do not perform unrelated refactoring.
20. Never claim a build or test passed without running it.