---
trigger: model_decision
description: "Apply when creating or changing ECHO-NET architecture, component boundaries, application behavior, mode transitions, shared interfaces, module dependencies, or system diagrams."
---

# Architecture and Design Rules

1. Read `ECHO-NET_IMPLEMENTATION_SPEC.md` before changing architecture.
2. Read `docs/ARCHITECTURE.md`, `docs/DESIGN.md`, and the decision register.
3. Preserve the distinction between Peacetime readiness and Crisis communication.
4. Mode changes remain user-controlled.
5. Do not introduce general social chat or nearby-person discovery into Peacetime Mode.
6. Separate UI, domain logic, persistence, networking, security, AI, and hardware adapters.
7. Define one authoritative owner for each important state.
8. Do not duplicate existing repositories, services, or state holders.
9. Do not assume documented target architecture already exists in source.
10. Record actual implementation separately from target design.
11. Maintain phone, portable relay, and drone node compatibility through explicit contracts.
12. Keep the drone flight controller outside the authority of networking and AI.
13. Escalate changes to approved protocol or data contracts.
14. Update architecture documentation when approved behavior changes.
15. Do not invent unspecified architecture decisions.