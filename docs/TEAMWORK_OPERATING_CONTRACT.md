# ECHO-NET Teamwork Operating Contract

## 1. Purpose

This document defines how multiple coding agents should cooperate on ECHO-NET.

The goal is to allow parallel work without conflicting edits, duplicated systems, incompatible interfaces, or unverified integration.

## 2. Main orchestrator responsibilities

The main agent is responsible for:

- Reading project instructions.
- Understanding the repository.
- Maintaining architectural consistency.
- Defining shared interfaces.
- Assigning subsystem ownership.
- Reviewing agent deliverables.
- Managing integration.
- Resolving conflicts.
- Maintaining decision documentation.
- Reporting test evidence.

The main agent must not blindly merge subagent output.

## 3. Suggested subsystem ownership

These are areas of responsibility, not permission to modify arbitrary files.

### Android application agent

Responsible for Android application structure, lifecycle, permissions, navigation, services, and integration.

### UI/UX agent

Responsible for Compose screens, UI state presentation, accessibility, status consistency, and design-system usage.

### Networking agent

Responsible for BLE/Wi-Fi adapters, discovery, DTN, packet forwarding, route state, duplicate handling, and transport contracts.

### Security agent

Responsible for identity, key agreement, encryption boundaries, authentication, integrity, replay defenses, and threat review.

### AI agent

Responsible for model runtime isolation, local inference, deterministic emergency engine integration, fallback, and AI safety.

### Drone/relay agent

Responsible for portable relay and drone companion architecture, telemetry contracts, role coordination, and hardware interface documentation.

### QA/integration agent

Responsible for test strategy, regression verification, cross-subsystem validation, and evidence collection.

## 4. Shared interface agreement

Before parallel implementation, agree on:

- Message identifiers and envelope.
- Priority values.
- Delivery-state model.
- Peer identity model.
- Trust-state model.
- Transport interface.
- Persistence ownership.
- Error representation.
- Event and observation contracts.

Do not allow each agent to invent its own version of these contracts.

## 5. File ownership

For each workstream, identify:

- Owned files.
- Read-only files.
- Shared interfaces.
- Files requiring orchestrator approval.

Avoid simultaneous editing of the same file.

If multiple agents need to change one shared file, serialize the changes through the main agent.

## 6. Handoff format

Every agent must report:

1. Task and purpose.
2. Files inspected.
3. Files changed.
4. Interfaces added or modified.
5. Assumptions.
6. Tests run.
7. Exact test results.
8. Remaining issues.
9. Security or migration risks.
10. Integration dependencies.

## 7. Integration policy

Do not merge incomplete implementations merely because they compile independently.

Integration must verify:

- Interface compatibility.
- State consistency.
- Persistence.
- Error handling.
- Cancellation and lifecycle.
- Security.
- Regression behavior.
- End-to-end flows.

## 8. Architecture decision escalation

Agents must not independently change:

- Operating-mode rules.
- Message semantics.
- Routing protocol.
- Cryptographic suite.
- Key lifecycle.
- Data migration strategy.
- AI safety boundaries.
- Drone flight-safety boundary.
- Multi-drone authority model.

These decisions must be escalated to the main agent and user.

## 9. Simulation policy

A simulated transport must be visibly identified as simulation.

A simulated result cannot be used as evidence of physical radio communication.

## 10. Verification policy

Every workstream must provide tests or a reason why tests cannot yet be performed.

Physical tests must record device/hardware details.

Simulations must be labelled.

No agent may mark a subsystem complete merely because its UI exists.

## 11. Documentation responsibility

When architecture, interfaces, data models, security, or observable behavior changes, the owning agent must propose the corresponding documentation update.

The main agent ensures that the canonical specification and decision register remain consistent.

## 12. Safe parallelism

Parallelize independent work only after dependencies and contracts are clear.

Do not parallelize tightly coupled changes that require frequent edits to the same core files.

The integration agent should verify the combined result, not assume successful handoffs imply a correct system.

## 13. Completion report

The final Teamwork report should state:

- Work completed.
- Files changed.
- Tests run.
- Test results.
- Hardware verification.
- Known limitations.
- Open decisions.
- Any simulated behavior.
- Remaining blockers.