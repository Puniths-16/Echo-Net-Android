---
trigger: model_decision
description: "Apply when working on BLE, Wi-Fi Direct, peer discovery, routing, DTN, packet formats, message delivery, relay forwarding, congestion control, or network topology."
---

# Mesh and DTN Networking Rules

1. Read `docs/NETWORK_PROTOCOL.md`.
2. Discovery is not authentication.
3. Link connection is not route availability.
4. Route availability is not final delivery.
5. Relay receipt is not destination acknowledgement.
6. Use stable identifiers and duplicate suppression.
7. Persist eligible queued messages durably.
8. Bound retries, queues, packet sizes, and expiry.
9. Prevent uncontrolled broadcast storms and routing loops.
10. Give SOS the highest traffic priority.
11. Do not allow large media transfers to block urgent messages.
12. Handle link loss, partition, merge, restart, and route changes.
13. Distinguish simulated packet movement from real radio transmission.
14. Do not claim AODV, DSR, or another protocol unless it is actually selected and implemented.
15. Treat BLE and Wi-Fi Direct support as device-dependent.
16. Respect Android permission and background-execution limits.
17. Keep transport adapters separate from routing policy.
18. Report delivery uncertainty honestly.
19. Validate real A→B→C relay behavior on physical devices.
20. Update the protocol document when message or routing contracts change.