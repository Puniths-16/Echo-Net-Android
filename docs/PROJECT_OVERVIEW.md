# ECHO-NET Project Overview

## 1. Project identity

ECHO-NET is an offline-first decentralized emergency communication and rescue-support platform implemented as a native Android application with compatible external relay and drone nodes.

The project is designed for situations where conventional communication infrastructure becomes unreliable or unavailable.

## 2. Problem environment

Natural disasters and major emergencies can disrupt:

- Cellular towers.
- Internet service providers.
- Power infrastructure.
- Cloud services.
- DNS and routing infrastructure.
- Emergency service access.
- Public communication capacity.

The resulting communication vacuum can prevent people from sending SOS messages, sharing important information, obtaining guidance, or coordinating with rescue teams.

ECHO-NET is designed to preserve local communication and information handling under these conditions.

## 3. Operational philosophy

### 3.1 Infrastructure independence

Core local communication and reviewed emergency guidance should not depend on the internet.

Cloud and gateway connectivity may improve reach when available, but must not be mandatory for local operation.

### 3.2 Distributed nodes

Compatible phones, portable relays, and drones can participate as network nodes.

There is no permanent single coordinator for all communication.

### 3.3 Store-and-forward reliability

Messages remain locally stored when no suitable route exists.

They are forwarded when an eligible path becomes available, subject to expiry and policy.

### 3.4 Human-centered emergency use

Users may be injured, panicked, visually impaired, working in darkness, or unfamiliar with networking technology.

The UI must make important actions and system states understandable.

### 3.5 Truthful communication status

The system must not imply delivery, responder action, location freshness, or network reliability without evidence.

## 4. Operating modes

### Peacetime Mode

Readiness and connectivity/system monitoring. It keeps emergency functionality prepared and preserves local data.

It is not a general social or nearby-person chat mode.

### Crisis Mode

Local emergency communication over available compatible radios and relay paths.

The user controls mode switching. The app may recommend Crisis Mode but must not switch unexpectedly.

## 5. Threat and failure environment

### Infrastructure threats

- Internet outage.
- Cellular failure.
- DNS failure.
- Power loss.
- Telecom congestion.
- Partial coverage.
- Intermittent gateway access.

### Network threats

- Packet loss.
- Duplicate packets.
- Routing loops.
- Broadcast storms.
- Network partition.
- Node disappearance.
- Malicious relay behavior.
- Limited battery and storage.

### Security threats

- Rogue nodes.
- Spoofed identity.
- Message tampering.
- Replay.
- Fake SOS messages.
- Fake gateway announcements.
- Unauthorized responder claims.
- Malicious cancellation.

### Human and usability threats

- Accidental SOS.
- Panic-driven actions.
- Low literacy.
- Injury or limited mobility.
- Cognitive overload.
- Misinterpretation of delivery status.

## 6. Disaster conditions considered

### Earthquake

Damaged buildings, tower failure, unstable GPS, isolated victims, and overloaded rescue teams.

### Flood

Power failures, water-damaged infrastructure, moving users, long disconnections, and changing network topology.

### Wildfire

Large geographic spread, mobility, smoke, visibility limitations, and communication congestion.

### Cyclone

Tower overload, partial connectivity, power failures, and rapidly changing network availability.

### Landslide and infrastructure collapse

Isolated groups, disconnected routes, and delayed delivery.

The system must not assume a single disaster type or a fixed network topology.

## 7. Intended technical foundation

- Native Android.
- Kotlin and Jetpack Compose.
- Room persistence.
- Hilt dependency injection.
- BLE and supported Wi-Fi peer links.
- MANET and DTN principles.
- Zero-trust security direction.
- Deterministic offline emergency guidance.
- Optional small local LLM.
- Portable dual-radio relays.
- Cooperative custom drone nodes.

## 8. Current implementation truth

This overview describes the project direction. Implementation status must be verified from the repository and recorded in `SOURCE_CODE_RECONCILIATION.md`.