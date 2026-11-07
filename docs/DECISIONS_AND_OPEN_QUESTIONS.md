# ECHO-NET Decisions and Open Questions Register

## 1. Purpose

This register protects decisions from being lost or silently changed.

Every new architecture decision must be added here.

## 2. Status definitions

- **CONFIRMED:** Explicitly selected or approved.
- **PROVISIONAL:** Discussed as a candidate, but not finalized.
- **SUPERSEDED:** Earlier proposal replaced by a newer decision.
- **OPEN:** No final decision yet.

## 3. Confirmed decisions

| ID | Topic | Current decision |
|---|---|---|
| DEC-001 | Platform | Native Android. |
| DEC-002 | Language/UI | Kotlin and Jetpack Compose. |
| DEC-003 | Design system | Material 3 direction. |
| DEC-004 | Dependency injection | Hilt direction. |
| DEC-005 | Local persistence | Room direction. |
| DEC-006 | Local radios | BLE and supported Wi-Fi Direct paths. |
| DEC-007 | Network architecture | MANET principles and DTN/store-and-forward. |
| DEC-008 | Mode switching | User controls Peacetime/Crisis mode changes. |
| DEC-009 | Peacetime behavior | Readiness/connectivity monitoring, not general social chat. |
| DEC-010 | AI model size | On-device LLM model file must be under 2 GB. |
| DEC-011 | Offline guidance | Reviewed deterministic guidance works independently of LLM. |
| DEC-012 | Relay equipment | Both portable dual-radio and drone-based relays. |
| DEC-013 | Drone build direction | Student-buildable custom quadcopter with flight controller, companion computer, communications module, and camera direction. |
| DEC-014 | Multi-drone | Cooperative multi-drone architecture from the start. |
| DEC-015 | Drone coordination | Hybrid distributed communication plus temporary search coordinator roles. |
| DEC-016 | Role reassignment | Automatic reassignment accepted for link loss/weakness, battery, failure, and new search areas. |
| DEC-017 | Human oversight | Operator review and override required. |
| DEC-018 | Flight safety | Separate from mesh, AI, and search coordination. |
| DEC-019 | SOS priority | Highest-priority traffic. |
| DEC-020 | Delivery semantics | Relay receipt is not final destination delivery. |
| DEC-021 | Location | SOS location is consent-based snapshot by default, not continuous tracking. |
| DEC-022 | Three-phone validation | Actual A→B→C relay must be tested using real devices. |
| DEC-023 | Existing Android project | Preserve current Android source as the starting point. |
| DEC-024 | Prototype AI model | Locked to Qwen3-0.6B GGUF Q4_K_M (~484 MB, Apache 2.0) as the sole prototype model; future model switching and dynamic downloads are deferred. |

## 4. Superseded proposals

| ID | Earlier proposal | Current interpretation |
|---|---|---|
| SUP-001 | Flutter/Dart | Superseded by native Android Kotlin direction. |
| SUP-002 | Golang routing backend | Historical proposal, not current selected app architecture. |
| SUP-003 | Automatic mode switching | Superseded by user-controlled mode switching. |
| SUP-004 | General Peacetime group chat and social networking | Superseded by readiness/connectivity-only Peacetime boundary. |
| SUP-005 | Qwen 3:14B as on-device app model | Incompatible with later under-2-GB model-file constraint. |
| SUP-006 | 3B router plus 35B MoE app runtime | Not compatible with current on-device model constraint. |
| SUP-007 | Web application or external framework replacements | Superseded by native Android Kotlin and Jetpack Compose codebase. |

## 5. Provisional concepts

| ID | Topic | Current interpretation |
|---|---|---|
| PRO-001 | True-Ping | Connectivity validation concept; exact packet and success definition open. |
| PRO-002 | ECDH | Intended key-agreement direction; exact suite open. |
| PRO-003 | Opus | Proposed voice codec; exact configuration open. |
| PRO-004 | CRDT | Proposed synchronization approach; exact data use open. |
| PRO-005 | DNS tunnelling | Candidate fallback only. |
| PRO-006 | Base64 SMS | Candidate fallback only. |
| PRO-007 | Internet/SMS gateway | Broader-system candidate; adoption open. |
| PRO-008 | Captive portal APK distribution | Historical candidate; not finalized. |
| PRO-009 | Thermal sensor | Optional drone payload. |
| PRO-010 | Autonomous survivor detection | Aspirational, requires validation. |
| PRO-011 | Autonomous relay-position adaptation | Aspirational and subject to flight safety. |
| PRO-012 | Offline map | Proposed, not confirmed in current available decisions. |
| PRO-013 | Satellite communication | Candidate emergency backhaul concept; unconfirmed and unresolved. |
| PRO-014 | LoRa integration | Candidate external radio hardware/relay bridge concept; unconfirmed and unresolved. |
| PRO-015 | Advanced autonomous drone search | Aspirational companion-computer concept; decoupled from mobile Android app. |

## 6. Open decisions

| ID | Question | Required decision |
|---|---|---|
| OPEN-001 | Future model expansion | Prototype model locked to Qwen3-0.6B Q4_K_M; multi-model selection, dynamic downloads, model catalogues, and runtime switching remain open for future phases. |
| OPEN-002 | Android toolchain | Verify current SDK, Kotlin, Gradle, and dependency versions. |
| OPEN-003 | Radio hardware | Select BLE/Wi-Fi chipsets, roles, antennas, and supported combinations. |
| OPEN-004 | Routing algorithm | Select and document actual MANET routing behavior. |
| OPEN-005 | Packet format | Define wire format and authenticated/mutable fields. |
| OPEN-006 | Queue policy | Define limits, retries, backoff, TTL, and fairness. |
| OPEN-007 | True-Ping | Define packet, timeout, and success criteria; decide if public internet endpoint or peer validation is used. |
| OPEN-008 | Cryptography | Select algorithms, key sizes, derivation, storage, rotation, and recovery. |
| OPEN-009 | Identity | Define offline trust bootstrap and responder enrollment. |
| OPEN-010 | SOS authority | Define acknowledgement and cancellation authority. |
| OPEN-011 | Media | Define codec, chunk size, bitrate, and size limits. |
| OPEN-012 | CRDT | Decide whether a CRDT is needed for a specific replicated data type. |
| OPEN-013 | Fallback | Decide whether SMS (e.g. Base64-over-SMS), gateway, DNS tunnelling, or captive portal will be adopted. |
| OPEN-014 | Portable relay | Select board, radios, antennas, battery, casing, and environmental requirements. |
| OPEN-015 | Drone hardware | Select flight controller, companion computer, communication module, and sensors. |
| OPEN-016 | Multi-drone coordination | Define leader/lease/role election, thresholds, and conflict handling. |
| OPEN-017 | Map | Decide whether geographic maps of nodes and survivor observations are included. |
| OPEN-018 | Offline languages | Select supported languages and speech assets. |
| OPEN-019 | Acceptance metrics | Approve measurable latency, reliability, PDR, battery, memory, and coverage targets. |
| OPEN-020 | Firebase responsibility | Reconcile earlier Firebase proposal with narrowed Peacetime readiness/monitoring scope; cloud sync is unconfirmed for Peacetime. |
| OPEN-021 | Satellite communication | Decide whether satellite communication backhaul is adopted, deferred, or out of scope. |
| OPEN-022 | LoRa integration | Decide whether external LoRa hardware integration or relay bridging is adopted, deferred, or out of scope. |
| OPEN-023 | Autonomous search & survivor detection | Define boundaries, algorithms, and separation between drone companion computer tasks and mobile Android app responsibilities. |

## 7. Change process

When a decision changes:

1. Record the previous decision.
2. Mark it SUPERSEDED if appropriate.
3. Add the new decision and date.
4. Explain the reason.
5. Identify affected documents and code.
6. Do not silently change protocol or data contracts.

## 8. Current rule

When unsure, preserve current behavior, mark the ambiguity OPEN, and ask for a decision before making an irreversible architecture change.