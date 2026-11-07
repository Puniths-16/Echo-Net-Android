# ECHO-NET Network Protocol Specification

## 1. Purpose

This document defines the networking responsibilities and protocol requirements for ECHO-NET.

It covers peer discovery, local links, multi-hop forwarding, DTN behavior, message metadata, priority, delivery semantics, and heterogeneous relay nodes.

Exact wire formats, routing algorithms, timers, and numerical limits remain open until explicitly selected.

## 2. Network assumptions

- No permanent infrastructure is required for local communication.
- Nodes may appear or disappear.
- Links may be intermittent.
- A discovered node may be unreachable for actual data transfer.
- A next hop may disappear during forwarding.
- Network partitions may persist.
- Device clocks may be inaccurate.
- Nodes have different capabilities and resource budgets.
- Messages may be delayed, duplicated, or reordered.

## 3. Transport layer

### 3.1 Bluetooth Low Energy

BLE is intended for discovery and supported communication/control exchange.

The implementation must distinguish scanning, discovery, connection, authenticated peer state, packet exchange, and route availability.

BLE alone does not create a complete multi-hop mesh. Multi-hop forwarding requires an application-layer relay protocol and appropriate radio/API support.

### 3.2 Wi-Fi Direct

Wi-Fi Direct may provide higher-throughput peer connectivity on compatible Android devices.

The implementation must account for:

- Supported Android versions.
- Group ownership behavior.
- Permissions.
- Radio concurrency.
- Connection and disconnection events.
- Device-specific limitations.
- Background operation limits.

### 3.3 Transport abstraction

Routing must not depend directly on one Android radio API.

Transport adapters should report their capabilities and link state to the mesh engine.

The mesh engine selects an eligible path based on supported capability and observed conditions.

## 4. Peer and link states

The logical peer/link model must distinguish:

1. Unknown.
2. Discovered.
3. Link requested.
4. Link established.
5. Authenticated or unverified.
6. Packet exchange confirmed.
7. Usable as a next hop.
8. Lost or unavailable.

A discovered device is not automatically trusted.

A connected link is not automatically an end-to-end route.

## 5. Connectivity validation

The earlier True-Ping concept was intended to distinguish a usable path from mere interface availability.

The historical proposal used a 32-byte ping to `8.8.8.8` when cellular connectivity was detected.

This remains provisional. A public endpoint response does not prove an emergency backend is reachable.

The final validation design must distinguish:

- Local link reachability.
- Peer packet exchange.
- Internet reachability.
- Emergency gateway reachability.
- End-to-end recipient delivery.

Exact packet format, timeout, retries, and success semantics remain OPEN.

## 6. MANET routing

The mesh engine must maintain enough topology/link information to select a next hop where possible.

It must handle:

- Node arrival and departure.
- Link failure.
- Route invalidation.
- Route rediscovery.
- Duplicate suppression.
- Loop prevention.
- Expiry.
- Priority.
- Bounded forwarding.

No specific algorithm such as AODV or DSR has been finalized. The chosen algorithm must be documented with its assumptions, packet behavior, loop handling, and failure behavior.

## 7. DTN store-carry-and-forward

When no valid next hop exists:

1. Validate the packet.
2. Check expiry and policy.
3. Persist it durably.
4. Mark it queued.
5. Wait for a relevant link/route event.
6. Re-evaluate whether forwarding is permitted.
7. Forward when an eligible next hop exists.
8. Persist the new state.
9. Suppress duplicate processing.

A node may carry a packet while physically moving between communication opportunities.

A drone or portable relay may therefore act as a mobile bridge even when there is no continuous end-to-end path.

## 8. Logical packet envelope

The eventual wire protocol must provide fields equivalent to:

| Field | Meaning |
|---|---|
| `message_id` | Stable unique identifier |
| `origin_id` | Sender identity reference |
| `destination` | Recipient or routing target |
| `message_type` | SOS, text, acknowledgement, cancellation, media metadata, etc. |
| `priority` | Emergency scheduling class |
| `created_at` | Creation timestamp |
| `expires_at` or TTL | Expiry policy |
| `sequence` / `version` | Update ordering and conflict handling |
| `payload` | Protected message content or chunk |
| `integrity` | Authentication and tamper detection |
| `routing_metadata` | Mutable or hop-specific forwarding state |
| `chunk_metadata` | Media-transfer metadata when applicable |

The protocol must explicitly identify immutable end-to-end authenticated fields and mutable hop-specific fields.

## 9. Message types

Logical message categories include:

- SOS.
- Emergency update.
- Emergency acknowledgement.
- SOS cancellation.
- Operational text.
- Voice-note metadata and chunks.
- Video metadata and chunks.
- Delivery receipt.
- Peer/link status.
- Relay telemetry.
- Drone telemetry.
- Search observation.

A message type must not be inferred solely from display text.

## 10. Priority queue

The required broad priority order is:

1. SOS.
2. Other emergency traffic.
3. Ordinary operational messages.
4. Large media and routine telemetry.

The earlier project notes also proposed different priority orderings for voice, text, and images. The precise ordering between non-emergency categories remains OPEN.

The scheduler must:

- Protect SOS traffic from media congestion.
- Keep queues bounded.
- Prevent unlimited retransmission.
- Support expiry.
- Avoid broadcast storms.
- Avoid permanent starvation of lower classes through a documented fairness mechanism.

## 11. Duplicate suppression and loop prevention

The protocol must prevent a packet circulating indefinitely.

Use stable identifiers and appropriate sequence/version data.

A node must recognize repeated packets and avoid duplicate user-visible delivery.

The exact cache lifetime and loop-prevention method remain OPEN.

## 12. Delivery states and receipts

| State | Meaning |
|---|---|
| Created | Local event/message generated |
| Queued | Persisted and waiting |
| Forwarding | Transmission attempt active |
| Forwarded | A next hop accepted it |
| Delivered | Destination acknowledged according to protocol |
| Expired | Valid delivery window ended |
| Failed | Terminal failure |
| Unknown | Stronger state cannot be confirmed |

A next-hop receipt is not final delivery.

An application must not convert a local simulation into a real delivery receipt.

## 13. Retry and expiry

Retry must be bounded and resource-aware.

Final protocol must specify:

- Retry conditions.
- Maximum attempts or lifetime.
- Backoff strategy.
- Expiry semantics.
- Manual retry policy.
- Queue capacity.
- Cleanup rules.
- Behavior after restart.

Numerical parameters are OPEN.

## 14. Network partitions

When the network splits:

- Each reachable partition continues local operation.
- Eligible messages are stored locally.
- The system must not invent reachability to other partitions.
- Updates are reconciled after links return.
- Duplicate events are suppressed.
- Conflicting SOS updates retain provenance and audit history.

## 15. Portable and drone relays

The system supports:

- Phone-to-phone links.
- Phone-to-portable-relay links.
- Phone-to-drone links.
- Portable-relay-to-drone links.
- Drone-to-drone links.
- Compatible multi-hop combinations.

Every path depends on the actual radio hardware and protocol implementation.

A portable or drone relay can carry messages between contacts using store-and-forward.

## 16. Media transfer

Media is sent asynchronously using chunked transfers.

The protocol must support chunk identity, integrity checking, retry, persisted progress, resume, and verified completion.

SOS and other urgent messages must take precedence over media.

Opus was proposed for voice compression in earlier material, but codec and bitrate are not finalized.

## 17. Congestion and resource exhaustion

Congestion handling must consider:

- Queue size.
- Message priority.
- Link quality.
- Node battery.
- Storage.
- CPU.
- Media transfer load.
- Repeated broadcasts.
- Malicious or accidental floods.

Exact congestion-control algorithms and thresholds remain OPEN.

## 18. Protocol validation

The protocol must be validated through:

- Three-phone A→B→C physical relay.
- Disconnection during forwarding.
- Restart recovery.
- Network split and merge.
- Duplicate packet reception.
- Expiry.
- Congestion.
- SOS priority.
- Relay receipt versus recipient delivery.
- Portable relay forwarding.
- Drone relay forwarding.
- Multi-drone coordinator loss and reassignment.