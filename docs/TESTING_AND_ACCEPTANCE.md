# ECHO-NET Testing and Acceptance Specification

## 1. Testing principles

Testing must establish actual behavior, not merely the presence of UI controls.

Every test result must identify whether it was:

- Unit tested.
- Integration tested.
- Instrumentation tested.
- Simulated.
- Tested on physical hardware.
- Not yet tested.

Do not claim unverified results.

## 2. Android build and test baseline

Inspect the current Gradle and test setup.

Potential commands, if supported:

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

Physical-device tests should record device model, Android version, permissions, radio state, and test configuration.

## 3. Message lifecycle tests

Verify:

- Message creation.
- Durable persistence.
- Queued state without a route.
- Forwarding when a route appears.
- Relay receipt semantics.
- Final endpoint acknowledgement.
- Expiry.
- Retry bounds.
- Duplicate suppression.
- Restart recovery.
- Link-loss recovery.
- Unknown delivery status.

## 4. Physical three-phone relay

Use three physical compatible phones.

Expected logical path:

`Phone A → Phone B → Phone C`

Verify:

1. A creates a message.
2. A sends it to B using the actual communication path.
3. B receives and validates it.
4. B forwards it to C.
5. C receives it.
6. Delivery status distinguishes each forwarding hop from final recipient acknowledgement.
7. Temporary link loss does not silently delete the message.
8. Reconnection allows eligible forwarding.
9. Duplicate transmission does not create duplicate user-visible messages.

A simulated single-device topology is not evidence of real multi-hop transmission.

## 5. SOS tests

Verify:

- SOS is persisted locally.
- SOS remains available when no peer is present.
- SOS uses highest priority.
- Acknowledgement is linked to the correct SOS.
- Cancellation is authenticated.
- Cancellation preserves history.
- Unverified SOS is not silently discarded.
- Location is consent-based.
- Stale location is marked.
- Conflicting updates are auditable.
- Relay receipt is not represented as rescue completion.

## 6. Security tests

Verify:

- Identity authentication.
- Trust-state transitions.
- Message integrity.
- Key agreement.
- Key confirmation.
- End-to-end encryption on supported paths.
- Replay rejection.
- Duplicate handling.
- Unauthorized cancellation rejection.
- Lost/revoked identity behavior.
- Malicious relay limitations.
- Queue-flood protections.

A dependency being present is not a security test.

## 7. Offline AI tests

Verify:

- Prototype model loading: Qwen3-0.6B GGUF Q4_K_M (~484 MB artifact size, well under 2 GB limit).
- Offline inference: text generation functions without cellular, Wi-Fi, or internet connectivity.
- Inference configuration: bounded context window (~4096 tokens) and short output limit are enforced.
- Execution mode: non-thinking mode operates as default for ordinary interactions to reduce response latency and compute.
- Response latency: cold load time, warm load time, and time-to-first-token (TTFT) are measured.
- Runtime RAM consumption: active memory footprint is measured separately from artifact file size on target Android devices.
- Runtime resilience: initialization failure, missing model, corrupt GGUF, or ABI incompatibility does not crash the app.
- Fallback state: model-unavailable and error states are clearly exposed in UI without degrading core messaging or SOS.
- Emergency-rule independence: deterministic emergency protocols, CPR/first-aid FSMs, and triage operate offline without the LLM loaded.
- Emergency intent safety: conversational/informational queries do not trigger false-positive SOS alerts.
- Resource limits: low-resource, power-saving, and thermal-throttling conditions degrade gracefully.
- Safety boundaries: AI output is flagged as advisory and does not claim medical certainty, invent responder confirmations, or alter emergency protocols.

## 8. Media tests

Verify:

- Voice and video creation where supported.
- Chunk framing.
- Integrity checking.
- Interrupted transfer.
- Resume after link recovery.
- Resume after process restart.
- Incomplete media is not shown as complete.
- Queue priority prevents media from blocking SOS.

## 9. Portable relay tests

Verify on selected physical hardware:

- BLE discovery and exchange.
- Wi-Fi link behavior.
- Compatible multi-hop forwarding.
- Store-and-forward.
- Queue persistence.
- Link recovery.
- Battery impact.
- Hardware and Android compatibility.
- Correct delivery-state reporting.

## 10. Drone tests

Use a controlled and safe test environment.

Verify:

- Drone companion computer joins the network.
- Compatible phone/relay link works.
- Packet queues persist.
- Mobile bridge behavior works when contact opportunities are intermittent.
- Telemetry reflects actual readings.
- Loss of one drone does not stop all reachable nodes.
- Coordinator reassignment works under defined conditions.
- Human override works.
- Flight safety is independent of networking.

## 11. Multi-drone tests

Verify:

- Drone discovery and identity.
- Shared operational status.
- Temporary search coordinator behavior.
- Search-sector assignment where implemented.
- Coordinator unavailability.
- Automatic role reassignment.
- Partitioned operation.
- Reconciliation after connectivity returns.
- Duplicate observation handling.
- Human review and override.

Simulation results must be labelled as simulation.

## 12. Performance metrics

Measure actual values for:

- Message latency.
- SOS delivery time.
- Packet delivery ratio.
- Relay success.
- Acknowledgement time.
- Queue delay.
- Recovery time.
- Media transfer completion.
- CPU.
- Memory.
- Storage.
- Radio activity.
- Battery consumption.
- Thermal behavior.
- Cryptographic overhead.

Earlier project notes mentioned targets such as PDR above 95% in a four-hop environment, text latency below 500 ms, and local inference TTFT below 3 seconds. These are historical targets, not verified results or guaranteed requirements. They must be explicitly adopted and measured before being reported as acceptance criteria.

## 13. Evidence

Keep:

- Device and OS information.
- Build configuration.
- Test steps.
- Logs.
- Screenshots where useful.
- Measured results.
- Known limitations.
- Whether results were physical or simulated.

## 14. Definition of verified behavior

A feature is not verified merely because a screen or button exists.

Verification requires appropriate functional behavior, persistence, error handling, tests, and physical hardware evidence where relevant.