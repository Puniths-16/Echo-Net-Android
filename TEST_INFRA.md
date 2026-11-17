# E2E Test Infra: ECHO-NET Android

## Test Philosophy
- **Opaque-box & Requirement-driven**: Derived strictly from `ORIGINAL_REQUEST.md` and user-facing specifications (`docs/DESIGN.md`, `docs/NETWORK_PROTOCOL.md`, `docs/SECURITY_MODEL.md`, `docs/UI_UX_SPECIFICATION.md`, `docs/AI_AND_TRIAGE.md`), independent of internal class names or private implementation details.
- **Methodology**: 4-Tier Systematic Design:
  1. **Tier 1 - Feature Coverage**: $\ge 5$ test cases per feature covering representative inputs and happy paths in isolation.
  2. **Tier 2 - Boundary & Corner Cases**: $\ge 5$ boundary cases per feature (zero/negative values, max payload limits, empty strings, rapid reconnection, clock drift, process death).
  3. **Tier 3 - Cross-Feature Combinations**: Pairwise interaction testing across subsystems (Identity ↔ BLE ↔ Wi-Fi Direct ↔ DTN Queue ↔ SOS Priority ↔ Deterministic Triage).
  4. **Tier 4 - Real-World Application Scenarios**: Multi-node end-to-end disaster rescue workloads (Phone A -> Phone B -> Phone C ad-hoc relay, link-loss carry-forward, mass casualty triage with active SOS dispatch).

## Feature Inventory & Test Coverage Mapping
| # | Feature | Source (Requirement) | Tier 1 (Count) | Tier 2 (Count) | Tier 3 (Pairwise) | Assigned Milestone |
|---|---------|---------------------|:--------------:|:--------------:|:-----------------:|:------------------:|
| 1 | Local Recoverable Git Baseline | ORIGINAL_REQUEST §R1 | 5 | 5 | ✓ | M1 |
| 2 | Baseline Build Verification | ORIGINAL_REQUEST §R1 | 5 | 5 | ✓ | M1 |
| 3 | Stable Device Identity & Short ID | SECURITY_MODEL §5, DEC-004 | 5 | 5 | ✓ | M1 |
| 4 | Cryptographic Key Management | SECURITY_MODEL §5 | 5 | 5 | ✓ | M1 |
| 5 | Peer Trust-State Representation | SECURITY_MODEL §2, UI_UX_SPEC §5 | 5 | 5 | ✓ | M1 |
| 6 | Out-of-Band Device Verification | SECURITY_MODEL §2, DEC-010 | 5 | 5 | ✓ | M1 |
| 7 | Secure Key Association & E2EE Foundation | SECURITY_MODEL §5 | 5 | 5 | ✓ | M1 |
| 8 | User-Controlled Mode Switching | DEC-008, AGENTS §4 | 5 | 5 | ✓ | M1 |
| 9 | Cryptographic Claim Truthfulness | AGENTS §6, §11 | 5 | 5 | ✓ | M1 |
| 10 | BLE Advertising & Capability Beacon | NETWORK_PROTOCOL §2, ORIGINAL_REQUEST §R2 | 5 | 5 | ✓ | M2 |
| 11 | BLE Scanning & Peer Discovery | NETWORK_PROTOCOL §2, ORIGINAL_REQUEST §R2 | 5 | 5 | ✓ | M2 |
| 12 | Disappearance & Stale Peer Aging | NETWORK_PROTOCOL §2, AGENTS §11 | 5 | 5 | ✓ | M2 |
| 13 | Wi-Fi Direct P2P Group Formation | NETWORK_PROTOCOL §3, ORIGINAL_REQUEST §R2 | 5 | 5 | ✓ | M2 |
| 14 | Multi-Client TCP Socket Transport | NETWORK_PROTOCOL §3, ARCHITECTURE §4 | 5 | 5 | ✓ | M2 |
| 15 | 7-Byte Binary Packet Framing | NETWORK_PROTOCOL §3 | 5 | 5 | ✓ | M2 |
| 16 | Out-of-Band HELLO Identity Exchange | NETWORK_PROTOCOL §3 | 5 | 5 | ✓ | M2 |
| 17 | Multi-Hop MANET Forwarding | NETWORK_PROTOCOL §4, ORIGINAL_REQUEST §R2 | 5 | 5 | ✓ | M2 |
| 18 | Broadcast Packet Support | NETWORK_PROTOCOL §4, ORIGINAL_REQUEST §R2 | 5 | 5 | ✓ | M2 |
| 19 | Duplicate Suppression & Packet Cache | NETWORK_PROTOCOL §4, SECURITY_MODEL §6 | 5 | 5 | ✓ | M2 |
| 20 | TTL & Hop Count Enforcement | NETWORK_PROTOCOL §4 | 5 | 5 | ✓ | M2 |
| 21 | Candidate Selection & Route Scoring | NETWORK_PROTOCOL §4 | 5 | 5 | ✓ | M2 |
| 22 | DTN 9-State Lifecycle Management | NETWORK_PROTOCOL §4, DATA_MODEL §3 | 5 | 5 | ✓ | M3 |
| 23 | Persistent Store-Carry-Forward Queue | NETWORK_PROTOCOL §4, ORIGINAL_REQUEST §R3 | 5 | 5 | ✓ | M3 |
| 24 | Priority-Ordered Transmission Scheduling | NETWORK_PROTOCOL §4, DEC-015 | 5 | 5 | ✓ | M3 |
| 25 | Emergency SOS Deliberate Activation | DESIGN §3, UI_UX_SPEC §3 | 5 | 5 | ✓ | M3 |
| 26 | Emergency SOS Persistent Storage | DESIGN §3, ORIGINAL_REQUEST §R3 | 5 | 5 | ✓ | M3 |
| 27 | Privacy-Respecting Location Sharing | SECURITY_MODEL §7, ORIGINAL_REQUEST §R3 | 5 | 5 | ✓ | M3 |
| 28 | SOS Acknowledgement & Cancellation | DESIGN §3, ORIGINAL_REQUEST §R3 | 5 | 5 | ✓ | M3 |
| 29 | Persistent Chat Messaging via DTN | DATA_MODEL §3, ORIGINAL_REQUEST §R3 | 5 | 5 | ✓ | M3 |
| 30 | Authentic Message & Telemetry Statuses | AGENTS §11, UI_UX_SPEC §4 | 5 | 5 | ✓ | M3 |
| 31 | 12 Offline Emergency Protocols | AI_AND_TRIAGE §4, EmergencyProtocol.kt | 5 | 5 | ✓ | M4 |
| 32 | START Triage Rule Engine | AI_AND_TRIAGE §4, ORIGINAL_REQUEST §R4 | 5 | 5 | ✓ | M4 |
| 33 | Independent Deterministic Engine Execution | AI_AND_TRIAGE §1, AGENTS §5 | 5 | 5 | ✓ | M4 |
| 34 | Prototype Model Locking (Qwen3-0.6B GGUF) | AI_AND_TRIAGE §2, DEC-024 | 5 | 5 | ✓ | M4 |
| 35 | Model-Not-Installed State & Sideloading | AI_AND_TRIAGE §2, ORIGINAL_REQUEST §R4 | 5 | 5 | ✓ | M4 |
| 36 | Non-Thinking Mode & Bounded Context | AI_AND_TRIAGE §2, AGENTS §5 | 5 | 5 | ✓ | M4 |
| 37 | AI Runtime Safety Guard & Disclaimers | AI_AND_TRIAGE §3 | 5 | 5 | ✓ | M4 |
| 38 | Opaque-Box E2E Test Suite (Tiers 1-4) | TESTING_AND_ACCEPTANCE §2 | 5 | 5 | ✓ | M5 |
| 39 | Adversarial Coverage Hardening (Tier 5) | Project Pattern Final Milestone | 5 | 5 | ✓ | M5 |
| 40 | Physical Multi-Device Test Protocol | TESTING_AND_ACCEPTANCE §3 | 5 | 5 | ✓ | M5 |
| 41 | Source Code Reconciliation Update | ORIGINAL_REQUEST §R5 | 5 | 5 | ✓ | M5 |
| 42 | Final Structured Delivery Report | ORIGINAL_REQUEST §R5 | 5 | 5 | ✓ | M5 |

## Real-World Application Scenarios (Tier 4)
| # | Scenario | Features Exercised | Disaster Context | Complexity |
|---|----------|--------------------|------------------|------------|
| S1 | Multi-Hop Emergency SOS Transmission | F3, F10, F13, F14, F15, F17, F18, F24, F25, F26, F28 | Phone A initiates SOS with 3.0s deliberate hold in disaster zone without cellular; relayed across intermediate Phone B to rescue team at Phone C; returns delivery ACK | High |
| S2 | Partitioned Store-Carry-Forward DTN Delivery | F12, F17, F22, F23, F24, F29, F30 | Network partition separates Phone A and Phone C; Phone B moves physically between zones (store-carry-forward), draining queued packets upon contact establishment | High |
| S3 | START Triage Mass-Casualty Assessment | F31, F32, F33, F37 | Responder triages multiple casualties simultaneously: catastrophic arterial bleeding (overrides walking to RED), apnea (airway reposition), tachypnea, and minor wounds (GREEN) with deterministic offline guidance | High |
| S4 | SOS Authenticated Cancellation & Audit Durability | F26, F28, F30 | User safely cancels false alarm SOS; system broadcasts authenticated CANCEL packet across mesh while preserving non-destructive audit trail locally in Room | Medium |
| S5 | Zero-Trust Out-of-Band Fingerprint Verification | F3, F4, F5, F6, F7, F9 | Responders verify public key fingerprints out-of-band via QR/short ID; trust state upgrades to `VERIFIED`; secure shared secret established for session encryption | Medium |
| S6 | Offline AI Model Sideloading & Advisory Boundary | F33, F34, F35, F36, F37 | Sideloaded Qwen3-0.6B Q4_K_M GGUF model validated with magic header and SHA-256; non-thinking mode enforced; hallucinations stripped and disclaimers appended | Medium |

## Test Architecture
- **Test Runner**: Direct JVM/JUnitCore execution with cached Android and Kotlin SDK jars (`android.jar`, `kotlin-stdlib.jar`, `kotlinx-coroutines-core.jar`, `junit-4.13.2.jar`).
- **Pass/Fail Semantics**: Strict exit code 0. Zero failed assertions, zero unexpected exceptions.
- **Directory Layout**:
  - `app/src/test/java/com/echonet/app/e2e/` — E2E test suites (Tiers 1-4)
  - `app/src/test/java/com/echonet/app/adversarial/` — Adversarial stress test suites (Tier 5)
  - `docs/TESTING_AND_ACCEPTANCE.md` — Physical multi-device testing protocol and test logs

## Coverage Thresholds
- **Tier 1**: $\ge 5$ test cases per feature ($42 \times 5 = 210$ minimum tests)
- **Tier 2**: $\ge 5$ boundary cases per feature ($42 \times 5 = 210$ minimum tests)
- **Tier 3**: $\ge 42$ pairwise subsystem interaction test cases
- **Tier 4**: $\ge 6$ real-world disaster application scenarios
- **Total Minimum Target**: $\ge 468$ test cases across all tiers
