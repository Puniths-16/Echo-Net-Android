# ECHO-NET Implementation Specification

**Document:** Canonical consolidated implementation specification  
**Project:** ECHO-NET  
**Platform:** Native Android  
**Status:** Working technical baseline  
**Purpose:** Define system behavior, architecture, responsibilities, constraints, reliability, security, interfaces, and verification expectations.

## 1. System purpose

ECHO-NET is an offline-first decentralized emergency communication and rescue-support system.

It is intended to remain useful during disasters and infrastructure failures where cellular networks, internet services, cloud backends, electricity, or conventional emergency communication channels may be unavailable or overloaded.

The system combines:

- A dual-mode Android application.
- BLE and supported Wi-Fi peer connectivity.
- MANET-style decentralized communication.
- Delay-Tolerant Networking.
- SOS and emergency-message handling.
- Durable message and transfer storage.
- Secure identity and message handling.
- Offline reviewed emergency guidance.
- An optional local LLM (prototype locked to Qwen3-0.6B GGUF Q4_K_M, ~484 MB, well below the 2 GB ceiling).
- Portable Wi-Fi/Bluetooth rescue relay units.
- Custom drones acting as mobile network nodes.
- Cooperative multi-drone communication and search coordination.
- Human supervision and independent drone flight safety.

ECHO-NET is not a general social network or nearby-person chat product.

## 2. Product operating modes

### 2.1 Peacetime Mode

Peacetime Mode handles disaster readiness and connectivity/system monitoring.

It preserves local records, keeps emergency functionality ready, and informs users when connectivity or system readiness degrades.

It does not provide arbitrary nearby-user chat, social networking, community discovery, or QR-based social invitations.

### 2.2 Crisis Mode

Crisis Mode supports emergency communication over locally available compatible links.

It may use BLE, Wi-Fi Direct, portable relay nodes, and drone-based relay nodes where supported.

It must retain messages when disconnected and forward them when a valid route becomes available.

### 2.3 Mode control

The user controls Peacetime/Crisis transitions. The app may recommend entering Crisis Mode when connectivity fails, but must not silently switch modes.

Internet loss does not prove local peer availability. Local discovery does not prove route availability. Link availability does not prove recipient delivery.

## 3. Platform constraints

The existing native Android repository is the starting point.

Technology direction:

- Kotlin.
- Jetpack Compose.
- Material 3.
- Hilt.
- Room.
- Kotlin Coroutines and Flow.
- Android BLE APIs.
- Android Wi-Fi Direct APIs where supported.

Do not rewrite the existing application into Flutter or create a new Go backend without explicit approval.

All platform behavior must be checked against the actual Android SDK, target SDK, phone hardware, and repository configuration.

## 4. System nodes

The intended network contains heterogeneous nodes:

1. Android phone nodes.
2. Portable rescue-team dual-radio relay nodes.
3. Custom drone nodes with companion computers.

A node may have different radio capabilities, battery, processing power, sensors, and forwarding capacity. The network must not assume all nodes support every transport.

## 5. Logical architecture

The system is separated into:

- Presentation layer.
- Application/domain services.
- SOS and emergency protocol services.
- Messaging services.
- Peer discovery and transport adapters.
- MANET and DTN routing.
- Durable local persistence.
- Identity and cryptographic services.
- Offline emergency guidance.
- Optional local LLM inference.
- Portable relay firmware and networking.
- Drone companion networking and search coordination.
- Independent drone flight controller.

## 6. Networking requirements

### 6.1 Discovery

BLE and supported Wi-Fi peer mechanisms discover compatible nodes.

Discovery, connection, authentication, route availability, packet forwarding, and delivery are separate states.

### 6.2 Multi-hop

The network must support forwarding through intermediate nodes when compatible links and protocol behavior allow it.

The actual route is determined by the selected and documented routing implementation. No specific routing algorithm is finalized by this specification.

### 6.3 DTN

When no route exists, eligible messages are durably queued.

When an appropriate forwarding opportunity appears, the node may forward the message.

The system must handle disconnection, restart, network partitions, route changes, duplicate packets, expiry, and bounded retries.

### 6.4 Three-phone relay validation

The intended real-device relay validation uses three physical Android devices:

`Phone A → Phone B → Phone C`

Phone B must actually receive and forward the data. A UI animation or simulated state transition is not a real multi-hop communication test.

### 6.5 Portable and drone relays

Both portable dual-radio Wi-Fi/Bluetooth relays and drone-based relays are included.

A relay may bridge groups using compatible radio links and forwarding. A drone can act as a mobile store-and-forward node, not merely as a Wi-Fi signal extender.

Actual range and performance depend on hardware, antennas, environment, interference, and safe operation.

## 7. Message and SOS requirements

Each message must have a stable identifier and sufficient metadata for authentication, routing, priority, duplicate suppression, expiry, and delivery tracking.

Logical status must distinguish:

- Created.
- Queued.
- Forwarding.
- Forwarded/relayed.
- Delivered.
- Expired.
- Failed.
- Unknown/pending.

Relay receipt is not final delivery.

SOS is the highest-priority traffic. Other emergency messages take precedence over ordinary messages, media, and routine telemetry.

SOS must be persisted locally even when no route exists.

SOS acknowledgement, cancellation, update ordering, and conflict reconciliation must be authenticated and auditable according to the final security protocol.

Location attached to SOS is consent-based and is a snapshot by default. Continuous live tracking is not the default behavior.

Unverified SOS must not be silently discarded.

## 8. Persistence and media

Use durable local storage for messages, SOS records, packet state, receipts, and transfer progress.

Recovery must account for process termination, reboot, temporary link failure, and network partition.

Voice and short video are asynchronous media. Transfers should use chunks, integrity checks, resumable state, and verified completion.

Large media must not block SOS traffic.

## 9. Security requirements

The design uses zero-trust principles.

A nearby or discovered node is not trusted merely because it is present.

ECDH was discussed as the intended key-agreement direction. Exact cryptographic suite and lifecycle remain OPEN.

The final implementation must define identity authentication, key derivation, integrity protection, end-to-end encryption, replay defense, key storage, rotation, revocation, offline trust bootstrap, and recovery.

Link encryption and end-to-end content encryption are different properties.

Do not claim E2EE until the actual protocol and each supported path have been verified.

Trust display should distinguish Unverified, Verification needed, and Verified. A raw Bluetooth MAC address is not the primary user identity.

## 10. Offline AI and guidance

### 10.1 Prototype Model Selection

For the initial ECHO-NET prototype, the selected on-device generative language model is locked to:
- **Model:** Qwen3-0.6B (official repository: https://huggingface.co/Qwen/Qwen3-0.6B)
- **Deployment format:** GGUF
- **Quantization:** Q4_K_M
- **Expected file size:** Approximately 484 MB (exact size depends on the selected GGUF artifact), comfortably below the 2 GB hard ceiling.
- **License:** Apache 2.0
- **Status:** Sole on-device generative language model for the initial prototype.

### 10.2 Prototype Inference Behavior and Constraints

- **Scope:** Lightweight natural-language assistance and non-critical conversational support.
- **Inference mode:** Prefer non-thinking inference mode for ordinary interactions to reduce unnecessary computation, latency, and response length.
- **Context bounds:** Bounded context configuration (approximately 4096 tokens) and a short output limit, kept configurable.
- **Architecture bounds:** No separate AI router model, no multiple simultaneous LLMs, no mixture-of-experts (MoE) models, and no large models in the prototype.
- **Resource distinction:** Model file size (~484 MB) and actual runtime RAM usage are separate measurements. Runtime memory, latency, energy, thermal behavior, and device compatibility must be evaluated independently.

### 10.3 Emergency Rule Independence

- Reviewed deterministic offline emergency protocols, triage classification, and step-by-step guidance function completely independently of LLM inference.
- AI output is strictly advisory. Critical medical guidance, emergency classification, and safety-critical actions must NEVER depend exclusively on generated model responses.
- The model must not invent medical certainty, verified locations, responder identity, rescue confirmation, or current facts that the device cannot verify.

### 10.4 Future Model Expansion Strategy

- Design AI integration around an extensible interface (such as proposed `InferenceBackend` / `ModelLoader` contracts) so alternative compatible models can be incorporated in future phases.
- Future capabilities may include model availability/compatibility checks, downloading additional models, user selection between supported models, and device-resource-aware model recommendations.
- Do not implement model switching, model downloads, model catalogues, or multi-model concurrency in the current prototype; the prototype uses the single selected default model.
- Qwen 3:14B and the earlier 3B-router/35B-model concept are historical proposals, not prototype application runtimes.

## 11. Drone architecture

The drone direction is a student-buildable custom quadcopter using:

- Standard flight controller.
- Companion computer.
- Custom communication module.
- Ordinary camera as the initial search-payload direction.
- Optional thermal sensing.

The flight controller handles stabilization, motors, navigation, and flight safety.

The companion computer handles mesh participation, queues, telemetry, search processing, and coordination.

The architecture supports multiple cooperating drones from the beginning, even if initial hardware tests use one drone.

Communication is distributed without a permanent master drone. Temporary search-coordination roles may assign search sectors and collect observations.

Automatic role reassignment is accepted for weak links, low battery, failed drones, newly detected search areas, and changing coverage needs.

Human operators can review or override coordination.

Networking, AI, and search coordination must never override the flight controller's safety constraints.

## 12. User interface requirements

The application should provide an emergency-oriented dashboard, readable status, high contrast, clear controls, and low cognitive load.

It must distinguish:

- No peers.
- Discovered peer.
- Connected link.
- Authenticated peer.
- Route available.
- Queued message.
- Forwarded message.
- Delivered message.
- Stale or unavailable location.
- Unverified observation.
- Unavailable AI or radio capability.

Topology views and geographic maps are distinct.

Text-to-speech and multilingual offline guidance are desired directions, but exact language and offline asset support remain OPEN.

## 13. Reliability and resource limits

The system must consider:

- Battery consumption.
- CPU and memory.
- Storage and queue growth.
- Radio activity.
- Message duplication.
- Packet loss.
- Intermittent links.
- Process death.
- Network partitions.
- Device mobility.
- Media-transfer load.
- LLM resource consumption.
- Drone companion-computer resources.

Queues and retries must be bounded. Emergency traffic must be prioritized. No unmeasured range, delivery, latency, or capacity guarantee may be claimed.

## 14. Verification requirements

Verification must cover real three-phone relay behavior, SOS persistence, duplicate suppression, expiry, restart recovery, link recovery, security, offline guidance, model resource use, media resume, portable relays, and drone coordination.

Simulated results must be labelled as simulated.

Quantitative targets from earlier documents are provisional until explicitly adopted and measured.

## 15. Decision status

Confirmed decisions and open technical questions are maintained in `docs/DECISIONS_AND_OPEN_QUESTIONS.md`.

The actual source-code status is maintained in `docs/SOURCE_CODE_RECONCILIATION.md`.

This document describes intended system behavior. It does not assert that every component is implemented.