# Project: ECHO-NET Android

## Architecture
ECHO-NET is an offline-first decentralized emergency communication and rescue-support platform implemented as a native Android application using Kotlin, Jetpack Compose, Material 3, Hilt, Room, and Coroutines/Flow. It is decoupled into distinct layers:
- **Presentation Layer (UI/UX)**: Jetpack Compose single-activity architecture (`MainActivity.kt`, `EchoNetNavigation.kt`) with role-tailored high-stress screens: Status Dashboard, Emergency SOS, Offline AI Aid, Messages, Network Mesh Map, and Onboarding.
- **Domain & Application Layer**: ViewModels (`SosViewModel`, `AiAidViewModel`, `MessagesViewModel`, `NetworkViewModel`) orchestrating user intents, life-safety workflows, and state holders.
- **Data Layer - Persistence**: Room SQLite database (`echo_net_db` v3) persisting `dtn_packets`, `messages`, `threads`, `mesh_nodes`, `peer_identities`, `ai_messages`, `forwarding_events`, and `research_logs`. DataStore preferences for node identity and system configurations.
- **Data Layer - Identity & Security**: `IdentityManager` managing hardware-backed ECDH (`secp256r1`) keypairs in `AndroidKeyStore`, generating stable UUID device IDs, computing 8-hex public key fingerprints, and tracking peer trust states (`UNVERIFIED`, `VERIFICATION_NEEDED`, `VERIFIED`).
- **Data Layer - Transport & MANET Routing**: Multi-bearer networking combining BLE discovery/advertising (`BluetoothLeScanner`) and Wi-Fi Direct (`WifiP2pManager`) with TCP socket transport (port 8988) and 7-byte binary framing (`PacketFraming.kt`). Decentralized store-carry-forward DTN routing engine (`PacketForwardingEngine.kt`) supporting multi-hop forwarding, duplicate suppression, TTL enforcement, priority scheduling, and delivery ACKs.
- **Data Layer - Offline AI & Emergency Triage**: Fully offline deterministic emergency rule engine (`EmergencyFallbackEngine.kt`, `EmergencyProtocol.kt`) with 12 emergency protocols and START triage logic (RPM: Respiration, Perfusion, Mental Status) operating completely independently of LLM. Single prototype LLM integration (Qwen3-0.6B Q4_K_M GGUF, ~484 MB) with non-thinking mode, bounded context (4096 tokens), and graceful model-not-installed state with sideloading hooks.

## Feature Inventory
Every feature identified during the comprehensive specification mining and codebase survey is inventoried below with its assigned milestone:

| # | Feature | Description | Milestone | Source |
|---|---------|-------------|-----------|--------|
| 1 | Local Recoverable Git Baseline | Establish clean Git repo, configure `.gitignore` excluding secrets, `local.properties`, and large binaries, commit baseline | M1 | ORIGINAL_REQUEST §R1 |
| 2 | Baseline Build Verification | Clean Gradle compilation and execution of baseline unit test suites | M1 | ORIGINAL_REQUEST §R1 |
| 3 | Stable Device Identity & Short ID | Generate stable UUID `deviceId`, user-friendly name, and 8-hex short identifier decoupled from radio MAC addresses | M1 | SECURITY_MODEL §5, DEC-004 |
| 4 | Cryptographic Key Management | ECDH `secp256r1` keypair generation in `AndroidKeyStore` with software fallback; public key persistence | M1 | SECURITY_MODEL §5, ORIGINAL_REQUEST §R1 |
| 5 | Peer Trust-State Representation | Represent explicit peer trust states (`UNVERIFIED`, `VERIFICATION_NEEDED`, `VERIFIED`) in Room (`peer_identities`) | M1 | SECURITY_MODEL §2, UI_UX_SPEC §5 |
| 6 | Out-of-Band Device Verification | Workflow to verify peer fingerprints/QR codes and promote trust state to `VERIFIED` | M1 | SECURITY_MODEL §2, DEC-010 |
| 7 | Secure Key Association & E2EE Foundation | Implement shared secret derivation (`deriveSharedSecret`) and wire `PeerIdentityDao` to networking/UI | M1 | SECURITY_MODEL §5, ORIGINAL_REQUEST §R1 |
| 8 | User-Controlled Mode Switching | Enforce user-only switching between Peacetime and Crisis mode; remove silent auto-switching in `NetworkRepository` | M1 | DEC-008, AGENTS §4 |
| 9 | Cryptographic Claim Truthfulness | Remove unverified "E2E Encrypted" UI claims unless verified cryptographic protection is applied | M1 | AGENTS §6, §11 |
| 10 | BLE Advertising & Capability Beacon | Implement real `BluetoothLeAdvertiser` beaconing node capabilities and stable node identity | M2 | NETWORK_PROTOCOL §2, ORIGINAL_REQUEST §R2 |
| 11 | BLE Scanning & Peer Discovery | Implement real `BluetoothLeScanner` with runtime permissions (Android 12+ and legacy), scan throttling, and state handling | M2 | NETWORK_PROTOCOL §2, ORIGINAL_REQUEST §R2 |
| 12 | Disappearance & Stale Peer Aging | Age out stale BLE and Wi-Fi Direct peers based on `lastSeen` without fabricating RSSI or distance | M2 | NETWORK_PROTOCOL §2, AGENTS §11 |
| 13 | Wi-Fi Direct P2P Group Formation | Real `WifiP2pManager` discovery, connection initiation, and GO/Client negotiation | M2 | NETWORK_PROTOCOL §3, ORIGINAL_REQUEST §R2 |
| 14 | Multi-Client TCP Socket Transport | Group Owner concurrent client management on port 8988 with isolated receive loops and disconnect safety | M2 | NETWORK_PROTOCOL §3, ARCHITECTURE §4 |
| 15 | 7-Byte Binary Packet Framing | Strict 2-byte magic `0x45 0x43`, 1-byte version `0x01`, 4-byte big-endian length framing over TCP (max 64 KB) | M2 | NETWORK_PROTOCOL §3, PacketFraming.kt |
| 16 | Out-of-Band HELLO Identity Exchange | Exchange `HELLO` control packets upon socket connection to map IP addresses to cryptographic `echoNetNodeId` | M2 | NETWORK_PROTOCOL §3, PacketForwardingEngine.kt |
| 17 | Multi-Hop MANET Forwarding | Enable packet forwarding across intermediate hops; remove destination mismatch blocking in `PacketForwardingEngine` | M2 | NETWORK_PROTOCOL §4, ORIGINAL_REQUEST §R2 |
| 18 | Broadcast Packet Support | Support packet forwarding for destination `"BROADCAST"` (essential for emergency SOS and beacons) | M2 | NETWORK_PROTOCOL §4, ORIGINAL_REQUEST §R2 |
| 19 | Duplicate Suppression & Packet Cache | In-memory and Room duplicate detection by `packetId` and nonce to prevent routing loops and replay | M2 | NETWORK_PROTOCOL §4, SECURITY_MODEL §6 |
| 20 | TTL & Hop Count Enforcement | Decrement TTL, check expiration timestamps, increment `hopCount`, reject packets exceeding `maxHopCount` (default 10) | M2 | NETWORK_PROTOCOL §4, PacketForwardingEngine.kt |
| 21 | Candidate Selection & Route Scoring | Peer-aware candidate scoring for next-hop selection (link quality, battery level, role) | M2 | NETWORK_PROTOCOL §4, RelayCandidate.kt |
| 22 | DTN 9-State Lifecycle Management | Support `CREATION`, `QUEUED`, `STORED`, `FORWARDING`, `RELAYED`, `DELIVERED`, `ACKNOWLEDGED`, `EXPIRED`, `CANCELLED`, `FAILED` | M3 | NETWORK_PROTOCOL §4, DATA_MODEL §3 |
| 23 | Persistent Store-Carry-Forward Queue | Room persistence of DTN packets across process recreation, startup recovery of stuck packets (`recoverStuckForwarding`) | M3 | NETWORK_PROTOCOL §4, ORIGINAL_REQUEST §R3 |
| 24 | Priority-Ordered Transmission Scheduling | Strict 6-level priority scheduling (`CRITICAL_SOS=0`, `SOS=1`, `MEDICAL=2`, `HELP=3`, `INFO=4`, `NORMAL=5`) | M3 | NETWORK_PROTOCOL §4, DEC-015 |
| 25 | Emergency SOS Deliberate Activation | Swipe-to-confirm or 3-second hold activation to prevent accidental SOS triggers in panic situations | M3 | DESIGN §3, UI_UX_SPEC §3 |
| 26 | Emergency SOS Persistent Storage | Immediate Room insertion of SOS record prior to transmission attempts (guarantees local durability) | M3 | DESIGN §3, ORIGINAL_REQUEST §R3 |
| 27 | Privacy-Respecting Location Sharing | Consent-based GPS snapshot attachment to SOS; visible indicators for stale/missing location; no unconsented background tracking | M3 | SECURITY_MODEL §7, ORIGINAL_REQUEST §R3 |
| 28 | SOS Acknowledgement & Cancellation | End-to-end ACK tracking for SOS; authenticated cancellation packet broadcast by originator; non-destructive log preservation | M3 | DESIGN §3, ORIGINAL_REQUEST §R3 |
| 29 | Persistent Chat Messaging via DTN | Connect `MessagesRepository` to DTN packets; convert incoming network packets into Room `MessageEntity` | M3 | DATA_MODEL §3, ORIGINAL_REQUEST §R3 |
| 30 | Authentic Message & Telemetry Statuses | True textual message statuses (`Queued`, `Relayed`, `Delivered`, `Expired`, `Failed`); remove hardcoded 42ms ping latency | M3 | AGENTS §11, UI_UX_SPEC §4 |
| 31 | 12 Offline Emergency Protocols | Zero-dependency deterministic offline emergency guidance across CPR, bleeding, burns, choking, fractures, shock, etc. | M4 | AI_AND_TRIAGE §4, EmergencyProtocol.kt |
| 32 | START Triage Rule Engine | Simple Triage and Rapid Treatment (RPM: Respiration, Perfusion, Mental Status) classifying into Green/Yellow/Red/Black | M4 | AI_AND_TRIAGE §4, ORIGINAL_REQUEST §R4 |
| 33 | Independent Deterministic Engine Execution | Decouple triage & emergency advice from LLM; deterministic protocols execute independently and take priority over LLM | M4 | AI_AND_TRIAGE §1, AGENTS §5 |
| 34 | Prototype Model Locking (Qwen3-0.6B GGUF) | Lock on-device model target to Qwen3-0.6B Q4_K_M GGUF (~484 MB); eliminate multi-model catalogues and mock downloads | M4 | AI_AND_TRIAGE §2, DEC-024 |
| 35 | Model-Not-Installed State & Sideloading | Graceful UI and status handling when model is absent; sideloading hooks/instructions without downloading during run | M4 | AI_AND_TRIAGE §2, ORIGINAL_REQUEST §R4 |
| 36 | Non-Thinking Mode & Bounded Context | Enforce non-thinking mode (suppressing `<think>` tokens), bounded context (~4096 tokens), and short output limit (512 tokens) | M4 | AI_AND_TRIAGE §2, AGENTS §5 |
| 37 | AI Runtime Safety Guard & Disclaimers | Monitor thermal and battery thresholds; enforce emergency medical disclaimers; prohibit medical certainty claims | M4 | AI_AND_TRIAGE §3, AiRuntimeGuard.kt |
| 38 | Opaque-Box E2E Test Suite (Tiers 1-4) | Comprehensive test suite covering feature coverage, boundaries, pairwise combinations, and real-world disaster scenarios | M5 | TESTING_AND_ACCEPTANCE §2, ORIGINAL_REQUEST §R5 |
| 39 | Adversarial Coverage Hardening (Tier 5) | White-box adversarial testing for edge cases, resource exhaustion, and state machine transitions | M5 | Project Pattern Final Milestone |
| 40 | Physical Multi-Device Test Protocol | Step-by-step verification protocol for 3 physical Android devices (Phone A -> Phone B -> Phone C) | M5 | TESTING_AND_ACCEPTANCE §3, ORIGINAL_REQUEST §R5 |
| 41 | Source Code Reconciliation Update | Update `docs/SOURCE_CODE_RECONCILIATION.md` with exact implementation statuses, files, and verified evidence | M5 | ORIGINAL_REQUEST §R5 |
| 42 | Final Structured Delivery Report | Comprehensive delivery report covering Part 15 sections A through I | M5 | ORIGINAL_REQUEST §R5 |

## Milestones

| # | Name | Scope | Dependencies | Status |
|---|------|-------|-------------|--------|
| M1 | Baseline Stabilization, Android Core, Identity and Security (Agent 1) | Initialize Git repo, configure `.gitignore` (exclude `local.properties`, build artifacts, large binaries), verify clean baseline Gradle build and test execution; decouple node identity from radio MAC; implement stable UUID and short ID; trust-state representation (`UNVERIFIED`, `VERIFICATION_NEEDED`, `VERIFIED`); in-person verification workflow; wire `deriveSharedSecret` using ECDH and wire `PeerIdentityDao`; enforce user-controlled mode switching in `NetworkRepository`; remove unverified crypto claims; add identity & security tests | none | IN_PROGRESS |
| M2 | BLE Discovery, Wi-Fi Direct and MANET Routing (Agent 2) | Real BLE discovery and advertising with permissions and lifecycle; peer mapping from out-of-band `HELLO` packets; fix `PacketForwardingEngine` to enable multi-hop and broadcast forwarding; route selection, duplicate suppression, TTL/hop enforcement, congestion control; add BLE & MANET routing tests | M1 | PLANNED |
| M3 | DTN, Messaging and Emergency SOS (Agent 3) | 9-state DTN packet lifecycle (`CREATION` to `FAILED`); Room persistence across app recreation; integrate `MessagesRepository` with DTN wire packets; Emergency SOS deliberate trigger, local storage guarantee, location snapshot, authenticated cancellation, and destination ACK tracking; remove fake/hardcoded telemetry; add DTN & SOS tests | M2 | PLANNED |
| M4 | Offline AI and Deterministic Emergency Assistance (Agent 4) | START Triage rule engine (RPM criteria); guarantee independent deterministic execution without LLM dependency; fix inverted AI routing; lock prototype model to Qwen3-0.6B Q4_K_M GGUF with non-thinking mode and bounded context; remove 3-model catalogue and fake download loops; graceful model-not-installed sideloading hooks; add triage & AI safety tests | M1 | PLANNED |
| M5 | Final Acceptance, Dual-Track E2E Testing & Delivery Reporting | Execute Dual Track: E2E Test Suite creation (Tiers 1-4), publish `TEST_READY.md`, pass 100% E2E tests, Tier 5 adversarial coverage hardening; update `SOURCE_CODE_RECONCILIATION.md`, physical multi-device test protocol (Phone A -> B -> C), and final structured delivery report | M3, M4 | PLANNED |

## Interface Contracts

### Identity & Security ↔ MANET Transport & DTN
- **Public Key & Node ID Mapping**:
  - `IdentityManager.getIdentity(): Flow<DeviceIdentity>` provides `deviceId` (UUID string), `nodeName` (String), and `publicKey` (ByteArray).
  - Out-of-band `HELLO` packet wire contract:
    ```json
    {
      "packetId": "<uuid>",
      "sourceNodeId": "<local-device-id>",
      "destinationNodeId": "BROADCAST",
      "messageType": "HELLO",
      "priority": 4,
      "createdAt": 1700000000000,
      "payload": "{\"nodeName\":\"Pixel-Crisis\",\"publicKey\":\"<base64>\",\"capabilities\":[\"WIFI_DIRECT\",\"BLE\"]}"
    }
    ```
  - Transport layer receives `HELLO`, updates `MeshNodeEntity` with cryptographic `id = sourceNodeId` (NOT MAC address), and updates `PeerIdentityEntity`.
- **Packet Integrity & Authentication**:
  - `IdentityManager.deriveSharedSecret(peerPublicKey: ByteArray): ByteArray?` derives symmetric raw secret for link/session encryption.
  - Payloads without key exchange are truthfully tagged as unencrypted (`encrypted = false`).

### MANET Routing ↔ DTN Queue & Messaging
- **DTN Packet Submission**:
  - `PacketForwardingEngine.submitPacket(packet: DTNPacket): Boolean`: Inserts packet to Room database table `dtn_packets` with status `QUEUED`, triggers forwarding evaluation.
- **Packet Delivery Callback**:
  - When packet reaches destination (`destinationNodeId == localNodeId`), `WifiDirectTransportManager` checks `messageType`:
    - If `messageType == "CHAT"`: Deserializes payload into `MessageEntity`, inserts into `messageDao`, and creates a delivery ACK `DTNPacket` (`messageType == "ACK"`).
    - If `messageType == "SOS"`: Inserts into `messageDao` with highest priority, alerts UI, and returns ACK packet.
    - If `messageType == "ACK"`: Updates originating packet in `dtn_packets` to `ACKNOWLEDGED` and updates corresponding `MessageEntity.status = MessageStatus.DELIVERED`.

### Deterministic Emergency Triage ↔ AI Assistance
- **Emergency Query Evaluation Contract**:
  - `EmergencyFallbackEngine.evaluate(query: String, disasterMode: Boolean): TriageResult?`:
    - Evaluates query against START triage criteria (RPM: walking, breathing, perfusion, mental state) and 12 emergency protocols.
    - Returns `TriageResult(protocolId, category, urgency, instructions, isImmediateMedicalEmergency)` or `null` if not an emergency query.
  - In `AiAidViewModel`:
    - Query is evaluated FIRST against `EmergencyFallbackEngine`.
    - If `TriageResult != null`, deterministic instructions are returned immediately. LLM is NEVER used as primary generator for active emergencies.
    - If `TriageResult == null` (general inquiry), query is routed to `LlmInferenceService` (if model loaded) or advisory fallback.

## Code Layout
- `app/src/main/java/com/echonet/app/`
  - `EchoNetApp.kt`, `MainActivity.kt` — Application entry point and navigation host
  - `data/local/identity/` — `DeviceIdentity.kt`, `IdentityManager.kt`, Keystore crypto
  - `data/local/db/` — `AppDatabase.kt`, `Converters.kt`
  - `data/local/db/entity/` — Room entities (`DTNPacketEntity`, `MessageEntity`, `PeerIdentityEntity`, etc.)
  - `data/local/db/dao/` — Room DAOs (`DTNPacketDao`, `MessageDao`, `PeerIdentityDao`, etc.)
  - `data/local/mesh/` — BLE scanner/advertiser, Wi-Fi Direct P2P manager, `PacketForwardingEngine`, `PacketFraming`, `PacketSerializer`
  - `data/local/ai/` — `EmergencyProtocol`, `EmergencyFallbackEngine`, `StartTriageEngine`, `LlmInferenceService`, `ModelManifest`, `AiRuntimeGuard`
  - `data/repository/` — `NetworkRepository.kt`, `MessagesRepository.kt`
  - `ui/screens/` — UI screens (`sos/`, `messages/`, `ai/`, `network/`, `status/`, `onboarding/`)
- `app/src/test/java/com/echonet/app/` — Unit test suites
- `docs/` — System documentation (`SOURCE_CODE_RECONCILIATION.md`, `TESTING_AND_ACCEPTANCE.md`, etc.)
