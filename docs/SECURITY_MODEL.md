# ECHO-NET Security Model

## 1. Security objectives

ECHO-NET must protect emergency communication against interception, tampering, impersonation, replay, unauthorized updates, malicious relays, and resource-exhaustion attempts.

The design follows zero-trust principles.

A device must not be trusted solely because it is nearby, discovered, connected, or participating in the same local mesh.

## 2. Assets to protect

- SOS records.
- Message content.
- Location information.
- User/device identity.
- Responder identity and authority.
- Cryptographic keys.
- Delivery receipts.
- Emergency updates and cancellations.
- Media.
- Search observations.
- Network credentials and configuration.
- Local persisted data.

## 3. Threat actors and threats

Potential threats include:

- Malicious nearby devices.
- Impersonated responders.
- Spoofed SOS messages.
- Fake gateway announcements.
- Packet interception.
- Message modification.
- Replay attacks.
- Duplicate flooding.
- Unauthorized cancellation.
- Malicious relay nodes.
- Resource exhaustion.
- Stolen devices.
- False search observations.
- Compromised or malicious software.

## 4. Trust principles

The system must distinguish:

- Discovery.
- Link establishment.
- Identity verification.
- Authorization.
- Message integrity.
- End-to-end confidentiality.
- Delivery acknowledgement.

These are separate security properties.

## 5. Identity and trust display

User-facing trust labels:

- Unverified.
- Verification needed.
- Verified.

Use a friendly name and a stable short identifier.

A raw Bluetooth MAC address must not be the primary user-facing identity.

A device advertising a familiar name is not automatically authenticated.

## 6. Key agreement

ECDH was explicitly discussed as the desired key-agreement direction.

The final implementation must decide:

- Curve and key sizes.
- Authentication method.
- Public-key validation.
- Key derivation function.
- Session or message key model.
- Key confirmation.
- Replay resistance.
- Key rotation.
- Revocation.
- Lost-device recovery.
- Offline trust bootstrap.

No exact cipher suite is finalized by this document.

## 7. End-to-end encryption

The design requires end-to-end protection for private message content.

A relay should be able to forward protected content without automatically being able to read it.

Do not confuse:

- Link encryption.
- Hop-to-hop encryption.
- End-to-end encryption.
- Sender authentication.
- Responder authorization.
- Delivery receipt authentication.

Do not claim E2EE until the full protocol, keys, endpoints, relay paths, storage behavior, and error conditions have been reviewed and tested.

## 8. Message integrity and replay defense

Authenticated data must be protected against unauthorized modification.

The protocol must prevent old packets or acknowledgements from being accepted as new events.

Message identifiers, sequence/version metadata, nonces, or equivalent mechanisms must be designed and verified.

## 9. SOS integrity

SOS messages must not be silently discarded just because they are unverified.

The system must also protect users from false SOS flooding, impersonated rescue personnel, spoofed acknowledgements, and malicious cancellation.

Cancellation must be authenticated and preserve event history.

Conflicting updates must retain an auditable record.

## 10. Responder authorization

The project has discussed authorized responder enrollment, credentials, revocation, and key rotation.

The exact enrollment authority and offline trust-bootstrap process remain OPEN.

A cryptographically encrypted message from an unknown device does not automatically prove that its sender is an authorized responder.

## 11. Location privacy

Location data is sensitive.

SOS location is a consent-based snapshot by default, not continuous tracking.

The UI must show when location is unavailable, stale, or approximate.

Avoid unnecessary location data in routing headers or broadcast metadata.

## 12. Malicious relay handling

A relay may drop, delay, reorder, or selectively forward traffic.

End-to-end encryption cannot guarantee that a malicious relay will deliver a packet.

The implementation must validate packets, apply bounded queues, preserve end-to-end integrity, suppress duplicates, and report delivery uncertainty.

## 13. Resource-exhaustion controls

Protect against:

- Queue flooding.
- Excessive discovery.
- Repeated broadcasts.
- Oversized packets.
- Malformed packet parsing.
- Unbounded retries.
- Excessive cryptographic work.
- Media storage exhaustion.

Use validation, rate limits, bounded queues, size limits, and safe failure handling.

## 14. Secure local storage

The final implementation must define:

- Which records are sensitive.
- Which keys are protected by Android secure storage.
- Whether database encryption is required.
- Backup behavior.
- Export behavior.
- Deletion and retention policy.
- Recovery after device loss.

Do not store private keys or credentials in plaintext configuration files.

## 15. Security verification

Test:

- Authentication failures.
- Impersonation.
- Modified packets.
- Replay.
- Duplicate messages.
- Malicious cancellation.
- Unverified SOS handling.
- Key rotation and revocation.
- Offline authentication behavior.
- Relay confidentiality.
- End-to-end encryption across each supported transport.
- Resource exhaustion.

## 16. Security claim policy

Security claims must match evidence.

The presence of a crypto library is not proof of secure implementation.

A successful encrypted single-hop test is not proof that every multi-hop path is end-to-end secure.

The threat model and cryptographic protocol must be reviewed before making strong security claims.