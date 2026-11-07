# ECHO-NET UI/UX Specification

## 1. Design philosophy

ECHO-NET is designed for use during stressful and potentially dangerous situations.

The interface must favor clarity, reliability, accessibility, and truthful status over decorative complexity.

## 2. Design principles

- High contrast.
- Readable type.
- Large touch targets for critical actions.
- Clear action confirmation.
- Low navigation depth.
- Minimal unnecessary content.
- Explicit error states.
- Consistent delivery vocabulary.
- Accessible controls.
- No misleading success indicators.

## 3. Main application structure

The actual screen inventory must be reconciled with the current navigation implementation.

The intended application experience includes access to:

- Readiness/connectivity status.
- Crisis communication.
- SOS.
- Messages and emergency records.
- Network and peer status.
- Offline AI Aid and reviewed guidance.
- Relevant device/relay/drone status.

Do not assume every screen is already implemented.

## 4. Peacetime Mode

Show readiness and connectivity/system status.

The UI must not turn Peacetime Mode into general social chat or nearby-person discovery.

## 5. Crisis Mode

Prioritize emergency actions and state.

The UI should make it easy to understand whether:

- No peers are known.
- Peers have been discovered.
- A link is connected.
- A peer is authenticated.
- A route is available.
- A message is queued.
- A message was relayed.
- A message was delivered.
- A message failed or expired.

## 6. SOS interaction

The earlier design direction includes a large swipe-to-confirm SOS control.

The exact gesture must be reconciled with the current implementation.

The UI must:

- Make the action deliberate.
- Show that the SOS was created locally.
- Show queued status when no route exists.
- Show forwarding separately.
- Show destination acknowledgement only when confirmed.
- Preserve SOS history.
- Allow cancellation according to the authenticated protocol.
- Show location consent and freshness.

Do not show a successful network animation merely because the user pressed SOS.

## 7. Message interface

Show delivery state with text, not color alone.

Use consistent meanings:

- Queued.
- Forwarded.
- Delivered.
- Expired.
- Failed.
- Unknown.

The UI should never equate relay receipt with final delivery.

## 8. Trust interface

Show friendly name, stable short identifier, supported transport, link state, and trust state where available.

Trust labels:

- Unverified.
- Verification needed.
- Verified.

Do not present raw radio MAC addresses as identity.

## 9. Network interface

Show available node and link information honestly.

A topology diagram shows nodes and links. It does not automatically provide geographic location.

Do not invent a device's physical direction based only on a peer-discovery signal.

## 10. AI Aid

Show whether the local model is available.

If unavailable, the deterministic offline emergency guidance must remain usable.

Do not imply an LLM answer is a verified diagnosis or emergency-service response.

The user must be able to distinguish an informational question from an actual SOS event.

## 11. Relay and drone presentation

Where hardware is present and reporting data, show:

- Node identity.
- Link state.
- Battery state.
- Relay status.
- Queue status.
- Temporary role.
- Last update time.

Do not show fabricated telemetry.

## 12. Location and observations

Show timestamps, uncertainty, and freshness.

Do not treat old location as current.

Do not present AI/camera detections as confirmed survivors without verification.

## 13. Accessibility

High-stress UX should consider:

- Limited vision.
- Limited hearing.
- Injury.
- Shaking hands.
- Darkness.
- Low literacy.
- Cognitive overload.

Text-to-speech and multilingual offline guidance are desired. Exact language support remains open.

## 14. Visual design system

Inspect the current theme and reusable components.

Document:

- Colors.
- Typography.
- Spacing.
- Shape/radius.
- Elevation.
- Component variants.
- Status colors.
- Icon usage.

Do not invent a new system without reviewing the existing one.