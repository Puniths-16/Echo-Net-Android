---
trigger: model_decision
description: "Apply when changing local LLM integration, model assets, inference runtime, emergency rule engines, medical guidance, AI routing, or offline fallback behavior."
---

# Offline AI and Emergency Safety Rules

1. Read `docs/AI_AND_TRIAGE.md`.
2. The on-device model file must be under 2 GB.
3. Measure model file size separately from runtime memory.
4. Do not treat Qwen 3:14B or the old 3B-router/35B idea as the selected phone runtime.
5. Keep deterministic reviewed emergency guidance independent of the LLM.
6. AI initialization failure must not crash the application.
7. Missing AI must not disable SOS, messaging, or local guidance.
8. Distinguish informational questions from real emergency reports.
9. Avoid ambiguous keyword-only emergency triggers.
10. Do not let the LLM invent medical certainty, verified resources, responder identity, or delivery status.
11. Communicate uncertainty.
12. Do not delay reviewed emergency guidance while waiting for inference.
13. Do not treat AI-generated search detection as verified survivor confirmation.
14. Report actual model availability and errors.
15. Measure memory, latency, power, and thermal behavior on real devices.
16. Update AI documentation when model/runtime behavior changes.