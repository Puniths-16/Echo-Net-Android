---
trigger: model_decision
description: "Apply whenever changing cryptography, identity, authentication, authorization, E2EE, message integrity, location, responder trust, data retention, or security-sensitive code."
---

# Security and Privacy Rules

1. Read `docs/SECURITY_MODEL.md`.
2. Use zero-trust assumptions.
3. Do not trust a peer merely because it is nearby or discovered.
4. Separate identity, authentication, authorization, encryption, integrity, and delivery receipt.
5. Do not claim E2EE without reviewing the real protocol and supported paths.
6. Do not store private keys or secrets in plaintext configuration or source code.
7. Respect authenticated message origin and update ordering.
8. Protect against replay and duplicate processing.
9. Do not silently discard unverified SOS.
10. Do not allow unauthenticated cancellation to suppress SOS.
11. Treat responder authorization separately from encryption.
12. Minimize location data.
13. SOS location is consent-based and snapshot-oriented by default.
14. Protect queues and packet parsing against resource exhaustion.
15. Document key storage, rotation, revocation, and recovery.
16. Escalate cryptographic suite changes for approval.
17. Do not invent claims of regulatory or security compliance.