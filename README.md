# ECHO-NET

**Offline-first decentralized emergency communication and rescue-support platform.**

ECHO-NET is a native Android system designed to support emergency communication when internet access, cellular infrastructure, or conventional communication services become unreliable or unavailable.

It combines Android-native peer communication, MANET networking principles, Delay-Tolerant Networking, secure message handling, offline emergency guidance, portable rescue-team relays, and cooperative drone networking.

## Project principles

- Infrastructure-independent local communication.
- User-controlled operating modes.
- Emergency-first message prioritization.
- Durable message storage and store-and-forward.
- Observable and truthful delivery status.
- Zero-trust security design.
- Reviewed emergency guidance independent of AI.
- Cooperative phone, relay, and drone networking.
- Independent flight-safety boundary for drones.

## Technology direction

| Area | Direction |
|---|---|
| Platform | Native Android |
| Language | Kotlin |
| UI | Jetpack Compose |
| Design system | Material 3 |
| Dependency injection | Hilt |
| Local persistence | Room |
| Concurrency | Kotlin Coroutines and Flow |
| Local connectivity | Bluetooth LE and supported Wi-Fi Direct paths |
| Networking model | MANET principles and Delay-Tolerant Networking |
| AI | Deterministic emergency engine plus optional local LLM under 2 GB |
| Security | Zero-trust design, authenticated key agreement, end-to-end encryption requirements |
| Hardware extensions | Portable dual-radio relays and custom drone nodes |

The exact dependency versions and selected protocol implementations must be verified against the current repository and approved technical decisions.

## Operating modes

### Peacetime Mode

Readiness and connectivity/system monitoring. It preserves local records and keeps emergency functionality ready.

It is not a general social messenger or nearby-person chat mode.

### Crisis Mode

Supports local emergency communication through available compatible peers and relay paths. The user controls the mode transition. The app may recommend Crisis Mode but must not switch unexpectedly.

## Read before engineering

1. `AGENTS.md`
2. `ECHO-NET_IMPLEMENTATION_SPEC.md`
3. `docs/PROJECT_OVERVIEW.md`
4. `docs/DESIGN.md`
5. `docs/ARCHITECTURE.md`
6. The relevant subsystem documentation under `docs/`.

The `docs/` directory explains the product, architecture, networking, security, data, AI, drone/relay, Android, UI, and verification details.

## Repository truth

Documentation defines the intended system. The current source code defines what is actually present today.

Do not assume every documented capability is implemented. Check `docs/SOURCE_CODE_RECONCILIATION.md` for the latest source inspection.

Every capability must be identified as implemented, verified, simulated, incomplete, unsupported, blocked, or unknown.

## Build and test

Use the Gradle wrapper and the actual commands supported by the repository.

Common Android commands, subject to the project's configuration:

```bash
./gradlew tasks
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

On Windows:

```powershell
.\gradlew.bat tasks
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:assembleDebug
```

Do not claim a build or test passed unless the command was run and its result was checked.

## Documentation map

- `ECHO-NET_IMPLEMENTATION_SPEC.md`: consolidated implementation specification.
- `docs/PROJECT_OVERVIEW.md`: purpose and operational environment.
- `docs/DESIGN.md`: application behavior and interaction design.
- `docs/ARCHITECTURE.md`: system architecture and subsystem boundaries.
- `docs/NETWORK_PROTOCOL.md`: discovery, MANET, DTN, messages, and routing.
- `docs/SECURITY_MODEL.md`: identity, cryptography, privacy, and threats.
- `docs/DATA_MODEL.md`: persistence and logical records.
- `docs/AI_AND_TRIAGE.md`: local model and emergency guidance.
- `docs/DRONE_AND_RELAY_ARCHITECTURE.md`: drone and portable relay system.
- `docs/ANDROID_ENGINEERING.md`: Android platform conventions.
- `docs/UI_UX_SPECIFICATION.md`: UI and accessibility requirements.
- `docs/TESTING_AND_ACCEPTANCE.md`: verification requirements.
- `docs/DECISIONS_AND_OPEN_QUESTIONS.md`: approved decisions and unresolved questions.
- `docs/SOURCE_CODE_RECONCILIATION.md`: repository inspection record.
- `docs/TEAMWORK_OPERATING_CONTRACT.md`: multi-agent collaboration rules.

## Safety and accuracy

ECHO-NET is intended for emergency conditions. It must not provide false delivery confirmations, unverified rescue status, fabricated network metrics, or unsupported medical claims.

Reviewed emergency guidance must work without the LLM. Radio capabilities and drone behavior must be validated on actual hardware. Flight safety remains independent of the networking system.

## Current status

This README describes the intended project direction. Consult the source reconciliation report and test evidence for the current implementation status.