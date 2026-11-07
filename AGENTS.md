# ECHO-NET Agent Instructions

## 1. Project identity

You are working on ECHO-NET, a decentralized disaster-readiness, emergency communication, and rescue-support system.

ECHO-NET is an existing native Android project. Your responsibility is to understand and improve the existing repository while preserving the agreed architecture and requirements.

Do not assume that a requirement in the documentation is already implemented. Inspect the actual code before reporting implementation status.

## 2. Required documentation

Before making engineering changes, read:

1. `ECHO-NET_IMPLEMENTATION_SPEC.md`
2. `docs/PROJECT_OVERVIEW.md`
3. `docs/DESIGN.md`
4. `docs/ARCHITECTURE.md`
5. `docs/DECISIONS_AND_OPEN_QUESTIONS.md`
6. `docs/SOURCE_CODE_RECONCILIATION.md`
7. The relevant subsystem documentation.

For UI work, read `docs/UI_UX_SPECIFICATION.md`.
For networking work, read `docs/NETWORK_PROTOCOL.md`.
For security work, read `docs/SECURITY_MODEL.md`.
For database work, read `docs/DATA_MODEL.md`.
For AI work, read `docs/AI_AND_TRIAGE.md`.
For drone or radio-relay work, read `docs/DRONE_AND_RELAY_ARCHITECTURE.md`.
For Android platform work, read `docs/ANDROID_ENGINEERING.md`.
For verification, read `docs/TESTING_AND_ACCEPTANCE.md`.
For multi-agent work, read `docs/TEAMWORK_OPERATING_CONTRACT.md`.

If a document does not yet exist, do not invent its contents. Use the main implementation specification and report the missing documentation.

## 3. Source of Truth

Use this decision hierarchy:

1. Latest explicit user-approved project decisions.
2. Current approved implementation documentation (`ECHO-NET_IMPLEMENTATION_SPEC.md` and approved documents under `docs/`).
3. Earlier project decisions that have not been superseded.
4. Historical conversations and archived PDF material.

The uploaded project PDF is a historical project record. It contains decisions from different development stages. Do not treat every statement in it as a current requirement.

When two decisions conflict and no approved decision resolves the conflict, mark it unresolved. Never invent a resolution.

The repository's current behavior is evidence of what exists. It is not automatic proof that the behavior is correct or intended.

Keep superseded concepts as historical context where useful, but never treat them as current requirements.

## 4. Confirmed Project Direction

- ECHO-NET is a native Android application.
- Use the existing Kotlin and Jetpack Compose Android codebase.
- Do not introduce Flutter, a separate Go backend, or a web application as replacements for the current Android architecture.
- Preserve the existing Android repository and package structure unless a justified architecture change is approved.
- The technology direction is Kotlin, Jetpack Compose, Material 3, Hilt, Room, and Coroutines/Flow.
- Peacetime Mode focuses on readiness, connectivity, and system monitoring. It is not a general social messaging or community-discovery application.
- Crisis Mode provides decentralized emergency communication.
- The user remains in control of switching modes. The application may recommend Crisis Mode but must not silently switch modes.
- BLE, Wi-Fi Direct, and DTN-based store-carry-forward are central networking technologies where the device and Android version support them.
- The design must account for multi-hop communication, intermittent connectivity, message prioritization, and local persistence.
- Messages and emergency records requiring durability must be persisted.
- SOS traffic has the highest priority.
- Security follows a zero-trust design direction.

## 5. AI Constraints and Prototype Model

- **Selected Prototype Model:** Qwen3-0.6B (repository: https://huggingface.co/Qwen/Qwen3-0.6B, deployment format: GGUF, prototype quantization: Q4_K_M, expected file size: ~484 MB, license: Apache 2.0).
- Qwen3-0.6B Q4_K_M is the sole on-device generative language model for the initial prototype.
- Use the model for lightweight natural-language assistance and non-critical conversational support.
- Prefer non-thinking inference mode for ordinary interactions to reduce unnecessary computation and response length.
- Start with a bounded context configuration (approximately 4096 tokens) and a short output limit; keep these configurable.
- Do not introduce a separate AI router model, multiple simultaneous LLMs, mixture-of-experts (MoE) models, or large models in the prototype.
- Model file size (~484 MB, well within the 2 GB hard limit) and actual runtime RAM usage are separate measurements; measure runtime memory independently.
- Existing deterministic emergency rules, triage logic, and verified emergency protocols remain completely independent of the LLM.
- LLM responses are strictly advisory: critical medical guidance, emergency classification, and safety-critical actions must NEVER depend exclusively on generated model responses, claim unsupported medical certainty, or invent responder identities, rescue confirmations, or local resource locations.
- **Future Model Expansion:** Design the AI integration around an extensible interface so alternative compatible models can be added later (e.g., compatibility checks, downloading additional models, user model selection, device-resource-aware recommendations). Do not implement model switching, downloads, catalogues, or multiple models in the current prototype. The prototype must have one selected default model.
- **Android Integration Constraints:** Inspect the existing Android AI inference implementation before recommending runtime or dependency changes. Use `llama.cpp` where compatible for GGUF runtime support. Verify GGUF compatibility, model template handling, and Android ABI support before implementation. Do not replace an existing working runtime or introduce another inference framework without evidence that it is necessary.
- Qwen 3:14B and other large development models are not approved on-device application models; development-time AI tools and the model running inside ECHO-NET are different things.

## 6. Networking and Security Constraints

- Do not claim that communication is genuinely multi-hop until real device-to-device forwarding has been implemented and verified.
- A locally simulated packet status must never be presented as real network delivery.
- Distinguish queued, forwarded/relayed, delivered, expired, and failed messages.
- A relay receiving an SOS does not prove that the intended destination or rescue team received it (a relay receipt is not final recipient delivery).
- End-to-end encryption is a required security objective, but never claim it is operational until the implementation and communication paths have been verified.
- Do not claim particular radio ranges, guaranteed connectivity, or hardware compatibility without evidence.
- A discovered or nearby peer is not authenticated merely because it was discovered.

## 7. Drone and Rescue Architecture

- Preserve the architectural direction for portable relay units and drone-based communication relays.
- The network architecture should accommodate multiple relay nodes and future multi-drone cooperation.
- Multi-drone cooperation is a core architectural requirement, supporting distributed communication with temporary search-coordination roles.
- Automatic drone role reassignment is allowed for link loss/weakness, battery, failure, and new search areas, with human operator review and override.
- Flight safety remains independent of mesh, AI, networking, and search coordination. Networking and search software must never override independent flight-controller safety constraints.
- Distinguish communication relay functionality from drone flight control and autonomous search capabilities.
- Do not silently make thermal sensing, autonomous survivor detection, autonomous flight, or physical drone construction mandatory Android application tasks.
- Keep future hardware integration possible without unnecessarily coupling it to the mobile application.

## 8. Unconfirmed or Experimental Ideas

Do not automatically treat the following as approved, implemented features:

- DNS tunnelling.
- Base64-over-SMS emergency transmission.
- True-Ping validation using a public internet endpoint.
- Satellite communication.
- LoRa integration.
- Autonomous survivor detection.
- Advanced autonomous drone search.
- Large on-device language models.

Treat each according to its latest documented decision. If no decision exists, mark it as proposed or unresolved.

Do not silently assume Firebase cloud synchronization is part of the narrowed Peacetime feature set. Follow the latest approved decision about its role.

## 9. Implementation Evidence Rules

- Existing source code is the authority for what currently exists.
- Architecture documents describe intended design, not proof of implementation.
- Never invent source files, classes, APIs, database tables, dependencies, or completed functionality.
- Never fabricate test results, performance figures, packet delivery ratios, or network measurements.
- Clearly distinguish implemented, partially implemented, simulated, planned, and unverified behaviour.
- Inspect existing implementations before proposing replacements.
- Preserve working functionality unless an approved change requires modification.
- Before modifying code:
  1. Inspect the actual repository tree.
  2. Read relevant source files and their callers.
  3. Inspect Gradle configuration, dependencies, SDK settings, manifest, database, dependency injection, and tests relevant to the task.
  4. Identify existing behavior and limitations.
  5. Search for existing implementations before creating new ones.
  6. Avoid duplicate services, repositories, state holders, protocol implementations, and data models.
  7. Avoid broad refactors when a focused change is sufficient.
  8. Do not delete working functionality merely to simplify a new implementation.
  9. Preserve package names, database compatibility, navigation, and persisted data unless a justified change is approved.
  10. Do not place secrets, API keys, private keys, or credentials in source code or documentation.
- Do not assume paths, classes, methods, dependencies, database schemas, or APIs. Verify them in the repository.

## 10. Scope Protection

- Do not add features merely because they sound useful or technically impressive.
- Do not turn every architectural extension into a current implementation requirement.
- Do not remove important architecture provisions simply because their physical implementation is planned for later.
- Any significant change to an approved project decision requires explicit user approval.
- When information is insufficient, report the uncertainty instead of guessing.

## 11. Truthful Status Reporting

Every important capability must be classified as one of:

- Implemented and verified.
- Implemented but not verified.
- Simulated.
- Partially implemented.
- Planned.
- Unsupported by current hardware or Android version.
- Blocked.
- Unknown.

Never present simulated packet movement as real radio transmission.
Never present hardcoded metrics as measured results.
Never claim a peer is authenticated merely because it was discovered.
Never claim a packet is delivered merely because an intermediate relay accepted it.
Never claim that a rescue operation occurred merely because an acknowledgement was received.
Never claim E2EE merely because a cryptographic dependency is present.

## 12. Engineering Standards

- Follow existing Kotlin and Android conventions.
- Use coroutines and lifecycle-aware Flow collection appropriately.
- Separate UI, domain logic, persistence, transport adapters, cryptographic functions, and AI inference.
- Use Room as the durable data source where persistence is required.
- Keep state transitions explicit and testable.
- Make errors observable and recoverable.
- Do not block the main thread.
- Handle permission denial, unavailable hardware, process death, disconnection, and restart.
- Keep queues, packet sizes, and retries bounded.
- Prevent duplicate processing.
- Add tests for meaningful behavior and failure paths.
- Run relevant Gradle tests and builds after changes.
- Do not report tests as passed unless they were actually run.

## 13. Multi-Agent Collaboration

When Teamwork or multiple agents are used:

- Assign clear ownership of subsystems and files.
- Agree on shared interfaces and data contracts before parallel implementation.
- Do not allow agents to modify the same file concurrently.
- Require every agent to report files changed, assumptions, tests, and unresolved issues.
- Integrate through reviewed interfaces, not duplicated implementations.
- Run integration and regression tests after combining work.
- Keep architecture and decision documents synchronized with approved changes.
- Escalate significant architecture conflicts to the main agent and user.
- Do not let subagents make unapproved protocol or security decisions.

## 14. Change Discipline and Quality Principle

For each engineering change:

1. State the intended behavior.
2. Inspect the existing implementation.
3. Identify the smallest safe set of files to change.
4. Implement the required behavior.
5. Add or update tests.
6. Run relevant tests and builds.
7. Inspect the diff for unrelated modifications.
8. Report exact results and remaining limitations.
9. Update relevant documentation when architecture or observable behavior changes.

Do not silently expand requirements, change protocols, or replace the architecture.

Treat ECHO-NET as a reliability- and safety-sensitive engineering system, not merely a UI demonstration.
Prefer a smaller real capability over a larger simulated capability presented as real.
Prefer explicit limitations over false success.
Preserve the complete agreed architecture while making every change independently testable.
