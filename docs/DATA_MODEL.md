# ECHO-NET Data Model and Persistence Specification

## 1. Purpose

This document defines the logical data responsibilities and persistence expectations of ECHO-NET.

The actual Room entities, DAOs, migrations, and relationships must be inspected from the current repository before the physical schema is documented or changed.

Do not invent existing table names or schema versions.

## 2. Persistence principles

- Emergency records must survive normal screen navigation.
- Eligible messages must survive process termination and device restart.
- Queue state must be durable.
- Media-transfer progress must be recoverable.
- Duplicate data must not create duplicate user-visible events.
- Data retention must be explicit.
- UI state must not be the only location where critical records exist.

Room is the established Android persistence direction.

## 3. Logical record categories

The system requires logical representations for the following concepts. These are conceptual entities, not assertions that matching Room tables currently exist.

### 3.1 Device identity

Potential fields:

- Stable device identifier.
- Friendly display name.
- Identity public-key reference.
- Trust state.
- Enrollment state.
- Supported transports.
- Capability information.
- Last observed time.
- Revocation or disabled state.

Sensitive private keys must not be represented as ordinary database text fields.

### 3.2 Peer and link observations

Potential fields:

- Peer identifier.
- Transport type.
- Link state.
- Authentication/trust state.
- Last observed time.
- Link-quality observation where supported.
- Supported capabilities.
- Last failure information.

A link observation is not proof of end-to-end reachability.

### 3.3 Message record

Potential fields:

- Message ID.
- Origin identity reference.
- Destination or target.
- Message type.
- Priority.
- Encrypted or protected payload reference.
- Creation time.
- Expiry information.
- Version/sequence metadata.
- Current delivery state.
- Error/failure reason.
- Related thread or event reference where applicable.

### 3.4 DTN packet record

Potential fields:

- Packet ID.
- Message ID.
- Next-hop or target metadata.
- Queue state.
- Priority.
- Hop metadata.
- Retry count.
- Expiry.
- Last attempt time.
- Last forwarding result.
- Payload/chunk reference.

The actual wire packet and local database entity may have different fields.

### 3.5 SOS record

Potential fields:

- SOS ID.
- Origin identity.
- Emergency category.
- Creation time.
- Update version.
- Consent-based location snapshot.
- Location timestamp and accuracy where available.
- Authentication/trust state.
- Acknowledgement records.
- Cancellation state.
- Delivery state.
- Audit history.

Do not store continuous live location by default.

### 3.6 Acknowledgement record

Potential fields:

- Acknowledgement ID.
- Related message/SOS ID.
- Claiming responder identity.
- Verification/authorization state.
- Timestamp.
- Authentication data.
- Acknowledgement type.

An acknowledgement is not proof that rescue occurred.

### 3.7 Media-transfer record

Potential fields:

- Media ID.
- Type.
- Sender and destination references.
- File length.
- Chunk size/count.
- Integrity metadata.
- Completed chunks.
- Transfer state.
- Expiry/retention.
- Local storage reference.

### 3.8 Emergency protocol progress

Where step-by-step deterministic guidance requires progress, store only the information necessary to resume or display the user's active guidance state.

Avoid storing unnecessary medical or personal information.

### 3.9 Search observation

Potential fields:

- Observation ID.
- Source drone/device.
- Observation timestamp.
- Approximate location if available.
- Sensor type.
- Confidence information if produced by a validated method.
- Verification state.
- Related media reference.
- Human review information.

An observation is not a confirmed survivor record without an explicit verification process.

## 4. State ownership

Room or the durable data layer is authoritative for persisted records.

ViewModels expose observable state to the UI.

Screens must not maintain an unrelated in-memory copy as the only representation of SOS or message history.

## 5. State transitions

Message states must preserve the difference between queued, forwarding, forwarded, delivered, expired, failed, and unknown.

A process restart must not convert an unacknowledged message into delivered.

SOS cancellation must preserve the event history.

## 6. Identifiers and ordering

Use stable unique identifiers.

Do not rely only on wall-clock timestamps for ordering because clocks may be wrong or unsynchronized.

Use authenticated sequence/version metadata for conflict handling where appropriate.

## 7. Database migration safety

Before any schema modification:

1. Inspect current Room entities.
2. Inspect DAO queries.
3. Inspect database version.
4. Inspect migration history.
5. Search all call sites.
6. Add an explicit migration where necessary.
7. Test migration from existing supported versions.
8. Preserve existing user data.

Do not use destructive migration for convenience.

## 8. Retention and deletion

Define:

- Message expiry.
- SOS retention.
- Media retention.
- Queue cleanup.
- Audit history.
- User deletion.
- Secure deletion expectations.
- Export and backup behavior.

Emergency records must not be silently removed as ordinary cache data.

## 9. Actual schema documentation

After repository inspection, append an implementation inventory containing:

- Exact entity names.
- Exact primary keys.
- Exact columns and types.
- Foreign-key relationships.
- DAO operations.
- Indexes.
- Migration versions.
- Known inconsistencies.

Mark proposed logical records separately from actual implemented entities.