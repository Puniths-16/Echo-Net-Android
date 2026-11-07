# ECHO-NET Design Specification

## 1. Design objectives

The interface must remain understandable during emergency conditions.

Primary design objectives:

- Make SOS and emergency status easy to find.
- Reduce the number of decisions required during stressful interactions.
- Show connectivity and message delivery honestly.
- Keep reviewed offline guidance accessible.
- Distinguish verified information from unverified reports.
- Avoid unnecessary social or general-purpose messaging elements.
- Preserve consistency between network state and UI state.

## 2. Mode design

### 2.1 Peacetime Mode

Purpose: readiness and connectivity/system monitoring.

The interface should show relevant readiness information, current connectivity status, warnings, and access to emergency functions.

It should not introduce social group discovery or nearby-person chat.

### 2.2 Crisis Mode

Purpose: local emergency communication and rescue-support operation.

The interface should emphasize:

- SOS.
- Incoming emergency events.
- Message state.
- Local network status.
- Available peers.
- Trust state.
- Offline emergency guidance.
- Relevant operational records.
- Relay and drone status when available.

Mode switching remains user-controlled.

## 3. Emergency dashboard hierarchy

The dashboard should prioritize urgent information.

Recommended information order:

1. Active SOS state or immediate emergency action.
2. Incoming emergency alerts.
3. Network availability and known peers.
4. Message delivery and queue status.
5. Offline emergency guidance entry.
6. Relevant relay/drone/network operational status.
7. Less urgent diagnostics.

Do not place a large, non-urgent visualization above an active emergency state.

## 4. SOS interaction

SOS controls must be deliberate and usable with limited dexterity.

The earlier design direction includes a large swipe-to-confirm SOS slider.

The exact interaction must be inspected in the current implementation before replacing it.

Expected behavior:

- Clear emergency category selection when required.
- Clear confirmation that the event was created locally.
- Clear indication when it is queued.
- No false delivery animation.
- A visible cancellation mechanism with appropriate confirmation.
- Persistent event history.
- Location consent and freshness information when location is attached.

The UI must distinguish local SOS creation, forwarding, responder acknowledgement, and rescue completion. Rescue completion must never be inferred automatically.

## 5. Message interface

Messages must display meaningful status.

| Status | Suggested user meaning |
|---|---|
| Queued | Waiting for a route |
| Forwarded | Passed to another network node |
| Delivered | Recipient device acknowledged receipt |
| Expired | Delivery period ended |
| Failed | Delivery attempt ended unsuccessfully |
| Unknown | Current delivery status cannot be confirmed |

Do not use the word "Delivered" for a relay receipt.

## 6. Peer and trust presentation

A peer row may show:

- Friendly display name.
- Stable short device identifier.
- Connection state.
- Trust state.
- Supported link type.
- Last observed time when relevant.

Trust labels:

- Unverified.
- Verification needed.
- Verified.

A radio MAC address must not be used as the main user-facing identity.

## 7. Network status and topology

The UI may show known nodes and links.

A topology visualization represents network relationships, not exact geographic positions.

Do not invent direction or precise positions from RSSI or a discovered peer list.

If exact location is unavailable, state that it is unavailable.

## 8. AI Aid interaction

The offline AI interface must distinguish conversational assistance from reviewed emergency protocols.

The reviewed protocol path must be accessible without the LLM.

The UI must indicate when:

- The LLM is available.
- The model is not installed.
- The model failed to load.
- Runtime memory is insufficient.
- AI is disabled due to device resources.
- A deterministic emergency protocol is being used.

Do not create false emergency events from ambiguous words or casual questions.

## 9. Location and survivor observations

Location sharing must be consent-based.

Location data should display age/freshness and uncertainty when known.

Survivor observations must have a verification state such as reported, unverified, or confirmed only when the system has an explicit verification process.

AI or camera detection must not automatically be presented as a confirmed survivor.

## 10. High-stress accessibility

Design should account for:

- Darkness.
- Fear and panic.
- Injury.
- Shaking hands.
- Low literacy.
- Cognitive overload.
- Limited vision or hearing.
- No internet.
- Low battery.

Use high contrast, readable typography, large controls, clear labels, limited navigation depth, and accessible announcements.

Text-to-speech and multilingual offline guidance are desired directions. Exact language support remains open.

## 11. Visual design decisions

Do not invent brand colors, typography, iconography, motion, or exact layouts.

Inspect the current theme and screens. Document existing design tokens separately from proposed changes.

Any visual redesign must preserve critical status meaning and emergency accessibility.