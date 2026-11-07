# ECHO-NET Source Code Reconciliation

## 1. Purpose

This document records the difference between the intended ECHO-NET architecture and the actual current Android repository.

It must be updated after repository inspection and after substantial integration changes.

Do not fill it with assumptions.

## 2. Inspection metadata

| Field | Value |
|---|---|
| Repository path | To be recorded by inspecting the workspace |
| Inspection date | To be recorded |
| Git branch | To be recorded |
| Commit hash | To be recorded |
| Android Gradle Plugin | To be inspected |
| Kotlin version | To be inspected |
| Gradle version | To be inspected |
| Compile SDK | To be inspected |
| Target SDK | To be inspected |
| Minimum SDK | To be inspected |
| Package namespace | To be inspected |
| Database version | To be inspected |

## 3. Repository structure

Record the actual directory and module tree.

Do not copy a proposed structure from an old document and claim that it exists.

## 4. Application startup and navigation

Inspect and record:

- Application class.
- Main Activity.
- Startup initialization.
- Navigation graph.
- Main screens.
- Mode state ownership.
- Navigation state restoration.
- Notifications and deep links where present.

For each item, include actual path and class/function names.

## 5. Dependency injection

Record:

- Hilt application setup.
- Modules.
- Providers and bindings.
- Singleton-scoped services.
- Repository injection.
- Native library initialization behavior.
- Startup-time dependencies.

Identify any optional service whose failure can currently crash the application.

## 6. Persistence

Inspect:

- Room database.
- Entities.
- DAOs.
- Type converters.
- Migrations.
- Repositories.
- Database version.
- Data backup behavior.

Record actual tables, relationships, and known gaps.

## 7. Networking

Inspect:

- BLE scanning.
- BLE connection behavior.
- Wi-Fi Direct.
- Peer discovery cache.
- Transport adapters.
- Packet send/receive.
- DTN queue.
- Routing table.
- Duplicate suppression.
- Retry and expiry.
- Delivery receipts.
- Background services.

For each capability classify:

- Real implementation.
- Partial implementation.
- Simulation.
- Hardcoded value.
- UI-only.
- Missing.
- Unknown.

## 8. SOS

Inspect:

- SOS UI.
- Event creation.
- Packet generation.
- Queue persistence.
- Acknowledgement.
- Cancellation.
- History.
- Location consent.
- Priority handling.
- Restart recovery.

Record exact classes and methods.

## 9. AI and emergency guidance

Inspect:

- AI ViewModel.
- Rule engine.
- Emergency protocol FSM.
- Runtime manager.
- Native JNI integration.
- Model assets.
- Model loading.
- Error handling.
- Room persistence for chat/protocol progress.
- Fallback behavior.

Check that a missing native library cannot crash app startup or disable unrelated application functionality.

Check that the model file is under 2 GB if an app model has been selected.

## 10. Security

Inspect:

- Identity generation.
- Key storage.
- Key agreement.
- Encryption.
- Integrity.
- Authentication.
- Trust states.
- Replay defense.
- Security tests.

Do not infer end-to-end encryption from a dependency declaration.

## 11. Media

Inspect:

- Recording.
- Compression.
- File storage.
- Chunking.
- Transfer.
- Integrity.
- Resume.
- Retention.

## 12. UI and accessibility

Inspect:

- Theme.
- Colors.
- Typography.
- Navigation.
- SOS interaction.
- High contrast.
- TTS.
- Screen reader labels.
- UI status vocabulary.
- Error and unavailable states.

## 13. Drone and portable relay status

Record whether any actual code exists for:

- Portable radio relay.
- Drone companion networking.
- Drone telemetry.
- Multi-drone coordination.
- Search observations.
- Role reassignment.
- Human override.
- Flight-control interface.

If no code exists, mark it as not implemented in the inspected repository. Do not invent a file path.

## 14. Build and tests

Record:

- Build variants.
- Unit test source sets.
- Instrumentation tests.
- Gradle commands actually run.
- Test results.
- Known build failures.
- Device testing performed.

## 15. Reconciliation matrix

| Subsystem | Intended design | Actual implementation | Status | Evidence |
|---|---|---|---|---|
| Peacetime/Crisis behavior | See implementation specification | To inspect | Unknown | Actual source paths |
| SOS | Durable prioritized emergency event | To inspect | Unknown | Actual source paths |
| Messaging | Offline-capable messaging | To inspect | Unknown | Actual source paths |
| BLE | Supported peer discovery/communication | To inspect | Unknown | Actual source paths |
| Wi-Fi Direct | Supported peer communication | To inspect | Unknown | Actual source paths |
| DTN | Durable store-and-forward | To inspect | Unknown | Actual source paths |
| Security | Zero-trust and E2EE requirements | To inspect | Unknown | Actual source paths |
| AI Aid | Deterministic engine and optional LLM | To inspect | Unknown | Actual source paths |
| Media | Resumable asynchronous media | To inspect | Unknown | Actual source paths |
| Portable relay | Dual-radio relay | To inspect | Unknown | Actual source paths |
| Drone | Mobile relay/search node | To inspect | Unknown | Actual source paths |
| Multi-drone | Distributed coordination | To inspect | Unknown | Actual source paths |

## 16. Known issues

Record each observed issue with:

- ID.
- Severity.
- Exact source path.
- Relevant class/function.
- Reproduction steps.
- Root-cause evidence.
- Risk.
- Suggested resolution.
- Verification required.

Do not copy old bug reports as current without reproducing them.

## 17. Source-code change log

For every major integration update, record:

- Date.
- Commit.
- Files changed.
- Behavior changed.
- Tests run.
- Remaining limitations.

## 18. Final rule

This file is an evidence-based inspection record. An uninspected component must remain Unknown.