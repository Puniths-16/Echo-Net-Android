# Original User Request

## Initial Request — 2026-11-07T19:05:50Z

Use a team consisting of a Lead Coordinator (architecture, integration, dependency decisions and final acceptance), Agent 1 (Android Core, Identity and Security), Agent 2 (Networking and MANET), Agent 3 (DTN, Messaging and SOS), and Agent 4 (Offline AI and Emergency Assistance) to complete the approved ECHO-NET Android application using the existing codebase and project documentation for exploration and proof of concept.

Working directory: c:\Users\Punith\Documents\5th sem\echo-net\Echo-Net-Android
Integrity mode: development
The team must NOT:
- Overwrite or delete existing working code without justification
- Run destructive commands or reset the project without approval
- Expose or upload project source code, credentials, signing keys or secrets to external services
- Push to a remote repository
- Copy substantial open-source code without checking its licence and obligations
- Change the approved architecture, project scope or major dependencies without approval

## Requirements

### R1. Baseline Stabilization, Device Identity and Security
- Establish a local recoverable Git baseline without committing secrets, `local.properties`, or large model binaries, and verify baseline build status.
- Implement stable device identity, friendly device name, stable short identifier, trust-state representation, device verification workflow, and secure key association following `SECURITY_MODEL.md`.
- Implement secure local persistence and lifecycle/background operation handling without using changing Bluetooth MAC addresses as primary identity or treating discovery as proof of trust.
- Ensure all security and cryptographic claims are supported by implementation and test evidence.

### R2. BLE Discovery, Wi-Fi Direct Communication and MANET Routing
- Implement real Android BLE discovery handling runtime permissions, Bluetooth state, discovery lifecycle, device disappearance, scanning constraints, and errors without fabricating RSSI, distance, or peers.
- Implement real Wi-Fi Direct communication handling discovery, negotiation, group-owner/client roles, socket lifecycle, and data integrity.
- Implement decentralized MANET routing per `NETWORK_PROTOCOL.md` with peer-aware forwarding, multi-hop communication, route selection/updates, disconnection recovery, duplicate suppression, TTL/expiry, packet persistence, priority scheduling, and congestion control.

### R3. Delay-Tolerant Networking (DTN), Messaging and Emergency SOS
- Implement persistent store-carry-forward DTN queues distinguishing creation, queued, forwarding, relayed, delivered, expired, failed, and unknown states.
- Implement Emergency SOS as the highest-priority communication type with user confirmation, persistent local storage, offline queueing, delivery/acknowledgement tracking, and privacy-respecting location sharing.
- Implement persistent messaging with offline queues, authentic status indicators, and error recovery without seeding fake messages.

### R4. Offline AI and Deterministic Emergency Assistance
- Implement deterministic emergency rule engine and triage protocols that operate completely independently of the LLM.
- Implement a graceful model-not-installed state with sideloading hooks for Qwen3-0.6B Q4_K_M GGUF (~484 MB) via a compatible Android runtime (such as llama.cpp), ensuring deterministic emergency triage remains fully operational without downloading large binaries during the run.
- Ensure any LLM integration operates with non-thinking mode, bounded context, controlled generation length, and safe model loading/unloading without claiming unsupported medical certainty.

### R5. Requirement Traceability, Automated Testing and Delivery Reporting
- Maintain requirement traceability in `docs/SOURCE_CODE_RECONCILIATION.md` and update `docs/TESTING_AND_ACCEPTANCE.md` based on real implementation evidence.
- Execute automated Gradle builds and tests, validating Room persistence, routing, DTN state transitions, duplicate suppression, SOS priority, and offline fallbacks.
- Provide a comprehensive manual verification protocol for physical multi-device validation (Phone A -> B -> C) covering forwarding, disconnection/reconnection, and recovery.
- Deliver the structured final delivery report covering project status, team contributions, files changed, functional implementation, build/test results, physical device test protocols, security/AI status, blockers, and completion classification.

## Acceptance Criteria

### Build and Baseline
- [ ] Project builds cleanly using the existing Gradle wrapper and project configuration without introducing replacement frameworks or unauthorized dependencies.
- [ ] Local recoverable Git baseline established without committing secrets, `local.properties`, or large model binaries.

### Identity and Security
- [ ] Cryptographic identity, short identifier, and trust state are decoupled from Bluetooth MAC addresses and verified via unit tests.
- [ ] Security implementations (key establishment, encryption, authentication) match `SECURITY_MODEL.md` with unit and persistence tests.

### Networking and DTN
- [ ] BLE discovery and Wi-Fi Direct operate against real Android APIs, handling disconnections, state transitions, and permission denials.
- [ ] DTN store-carry-forward correctly persists packets in Room across process recreation and maintains distinct creation, queued, relayed, delivered, and expired states.
- [ ] Emergency SOS messages receive top transmission priority and persist until acknowledged or expired.

### AI and Emergency Triage
- [ ] Deterministic emergency triage and safety guidance remain fully operational when the LLM is absent or fails to load.
- [ ] Model-not-installed state is cleanly handled with sideloading hooks, and no large model binaries are downloaded during the run.

### Verification and Delivery
- [ ] `docs/SOURCE_CODE_RECONCILIATION.md` is updated with exact source files, verified statuses, and remaining gaps.
- [ ] Automated Gradle unit test suite passes for all implemented units, repositories, and state machines.
- [ ] A documented manual testing protocol for physical devices (Phone A -> B -> C) is delivered with exact step-by-step verification instructions.
- [ ] Final structured delivery report is provided matching Part 15 sections A through I.
