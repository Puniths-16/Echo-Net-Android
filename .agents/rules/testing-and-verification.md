---
trigger: model_decision
description: "Apply when writing tests, changing behavior, reporting implementation completion, measuring reliability, validating physical radios, or integrating multiple subsystems."
---

# Testing and Verification Rules

1. Read `docs/TESTING_AND_ACCEPTANCE.md`.
2. A screen or button is not proof of a completed capability.
3. Write tests for normal behavior and failure paths.
4. Verify persistence and restart recovery where required.
5. Verify permission denial and unavailable hardware.
6. Verify duplicate suppression and bounded retries.
7. Distinguish queueing, forwarding, and final delivery.
8. Label all simulated behavior.
9. Use physical-device testing for claims about radio communication.
10. Verify real A→B→C forwarding using three phones.
11. Test SOS priority under congestion.
12. Test security on actual supported communication paths.
13. Test offline guidance with AI unavailable.
14. Test media integrity and resume after interruption.
15. Test relay and drone failures in controlled conditions.
16. Test multi-drone coordinator loss and role reassignment.
17. Do not claim flight safety from networking simulation.
18. Record device, OS, configuration, and test evidence.
19. Do not invent performance metrics.
20. Report failures and limitations accurately.