# ECHO-NET Drone and Rescue Relay Architecture

## 1. Purpose

ECHO-NET includes portable rescue-team relay equipment and custom drone nodes.

Both are part of the intended communication architecture.

The drone architecture combines communication relaying and search-support observations. These functions must be designed together, while remaining separated from flight-safety control.

## 2. Custom drone direction

The accepted direction is a custom, student-buildable quadcopter using:

- An available standard flight controller.
- A companion computer.
- A custom communication module.
- An ordinary camera as the initial search-payload direction.
- Optional thermal sensing.

Specific boards, chipsets, antennas, camera models, flight controller, airframe, and battery are not finalized.

## 3. Software/hardware separation

### 3.1 Flight controller

Responsible for:

- Flight stabilization.
- Motor control.
- Navigation functions.
- Flight mode handling.
- Safety and failsafe behavior.

The networking and search software must not bypass or override these functions.

### 3.2 Companion computer

Responsible for:

- ECHO-NET network participation.
- Packet handling.
- DTN queues.
- Message forwarding.
- Link monitoring.
- Node telemetry.
- Search-data processing.
- Multi-drone coordination.
- Temporary role management.

### 3.3 Communication module

Responsible for compatible communication between:

- Drone and Android phones.
- Drone and portable relay units.
- Drone and other drones.

Exact radio hardware and protocol compatibility remain OPEN.

### 3.4 Search payload

The initial payload direction is an ordinary camera.

Thermal sensing is optional.

A machine-generated observation is not automatically a confirmed survivor record.

## 4. Drone as a first-class network node

A drone must be able to participate as a node in the same logical network.

Potential responsibilities include:

- Discovering compatible nodes.
- Relaying eligible messages.
- Holding packets when disconnected.
- Forwarding packets after a contact opportunity appears.
- Reporting battery and link status.
- Reporting its network role.
- Carrying search observations.
- Participating in temporary search coordination.

A drone is not merely a Wi-Fi signal booster. Its store-carry-and-forward behavior may allow it to carry messages between groups without a continuous end-to-end route.

## 5. Portable dual-radio relay units

The user selected portable rescue-team units supporting both Wi-Fi and Bluetooth.

The portable relay should:

- Connect to compatible devices.
- Exchange and relay supported packets.
- Store eligible messages during disconnection.
- Forward them when a route becomes available.
- Report battery status.
- Report link quality where available.
- Report queue and relay state.
- Respect message priority and expiry.
- Preserve the security properties required by the protocol.

The exact radio chipset, antenna, board, power source, firmware, casing, and protocols remain OPEN.

## 6. Combined relay paths

The architecture may support paths such as:

```text
Phone A
   |
Portable Relay
   |
Drone Relay
   |
Phone B
```

Another possible topology is:

```text
Phone Group 1
      |
   Drone 1
      |
   Drone 2
      |
Portable Relay
      |
Phone Group 2
```

These are logical examples. Actual path availability depends on compatible hardware, protocols, radio range, line of sight, interference, power, and operating constraints.

## 7. Cooperative multi-drone architecture

Multi-drone cooperation is part of the core architecture.

Communication/routing must be distributed. There must not be one permanent master drone whose failure stops the entire network.

Temporary search-coordination roles may exist.

A coordinator may:

- Assign search sectors.
- Distribute search task information.
- Collect observations.
- Coordinate temporary search activity.
- Report the coordination state.

The coordinator role must be transferable.

## 8. Automatic role reassignment

Automatic reassignment was explicitly accepted.

The system should evaluate role changes when:

- A drone has low battery.
- A communication link weakens.
- A drone becomes unavailable.
- A new search area is identified.
- Coverage changes.
- A drone's workload changes.
- A coordination node fails.

Decision inputs may include battery, link quality, coverage, search requirements, and node availability.

The exact scoring algorithm, thresholds, election protocol, lease, and conflict resolution remain OPEN.

## 9. Human supervision

Human operators must be able to review or override role decisions.

Automation must not silently issue unsafe flight behavior.

The UI must distinguish a suggested relay/search role from an executed flight command.

## 10. Network partition behavior

When drone groups become disconnected:

- Each reachable group continues local networking where safe.
- Queues remain local and durable.
- Temporary coordination may continue within each reachable group.
- Loss of one coordinator must not stop every network function.
- Updates are reconciled after connectivity returns.
- Duplicates and conflicting observations retain provenance.

## 11. Search observations

A search observation should preserve:

- Observation ID.
- Source node/drone.
- Timestamp.
- Location if available.
- Sensor type.
- Image/video reference where relevant.
- Confidence data only when a validated method produces it.
- Verification state.
- Human review information.

The exact data model remains subject to `DATA_MODEL.md`.

## 12. Flight safety boundary

Flight safety is independent of the ECHO-NET mesh and search system.

Networking, AI, coordination, and relay-placement recommendations cannot override flight-controller constraints.

Flight safety must account for:

- Battery depletion.
- Loss of control link.
- Navigation uncertainty.
- Obstacle/collision risk.
- Weather.
- Safe landing or failsafe behavior.
- Payload and power limitations.
- Applicable operating restrictions.

The exact flight controller and failsafe configuration must be selected and verified separately.

## 13. Performance and field validation

Test in controlled conditions:

- Phone-to-drone communication.
- Portable relay-to-drone communication.
- Drone-to-drone communication.
- Store-and-forward.
- Link-loss recovery.
- Queue persistence.
- Battery impact.
- Link quality.
- Coordinator failure.
- Role reassignment.
- Human override.
- Search observation provenance.

Do not claim radio range, search accuracy, or autonomous flight capability without evidence.