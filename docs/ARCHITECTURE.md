# ECHO-NET System Architecture

## 1. Architectural principles

ECHO-NET uses a layered, heterogeneous, offline-first architecture.

The design must:

- Separate user interface from networking and persistence.
- Separate transport-specific code from routing policy.
- Separate message content protection from hop-by-hop forwarding.
- Preserve data during disconnection.
- Avoid a permanent communication master node.
- Allow heterogeneous devices to expose different capabilities.
- Keep AI failure independent from core communication.
- Keep flight safety independent from networking and AI.

## 2. Logical architecture

```mermaid
flowchart TB
    UI[Compose UI]
    VM[ViewModels]
    APP[Application and Domain Services]

    SOS[SOS and Emergency Events]
    MSG[Messaging and Delivery]
    AI[Offline Guidance and LLM Adapter]

    MESH[Mesh and DTN Engine]
    DISC[Discovery and Transport Adapters]
    SEC[Identity and Cryptographic Services]
    DB[(Room and Durable Storage)]

    PHONE[Android Phone Nodes]
    PORTABLE[Portable Wi-Fi and Bluetooth Relays]
    DRONE[Drone Companion Computers]
    SEARCH[Search Observations]
    FLIGHT[Independent Flight Controller]

    UI --> VM --> APP
    APP --> SOS
    APP --> MSG
    APP --> AI
    SOS --> MESH
    MSG --> MESH
    MESH --> DISC
    MESH --> SEC
    MESH --> DB
    SOS --> DB
    MSG --> DB
    AI --> DB

    DISC <--> PHONE
    DISC <--> PORTABLE
    DISC <--> DRONE

    DRONE --> SEARCH
    DRONE -. safety-separated flight interface .-> FLIGHT
```

This is a target logical architecture. It does not assert that all modules currently exist.

## 3. Android application layers

### Presentation

Contains Compose screens, reusable UI components, navigation, and UI state rendering.

It must not contain transport implementation, database access logic, or cryptographic protocol decisions.

### ViewModel/application state

Coordinates user actions and exposes observable screen state.

It must collect repository/domain state using lifecycle-aware patterns.

### Domain/application services

Owns message creation, SOS lifecycle, mode behavior, protocol decisions, and coordination between subsystems.

### Repositories

Expose persisted data and domain operations to ViewModels.

Repositories should not duplicate protocol logic across screens.

### Local data layer

Room stores durable application records. DAOs provide database access. Database migrations must preserve existing data.

### Networking layer

Owns discovery adapters, link managers, packet exchange, routing, DTN queues, retry, expiry, and delivery tracking.

### Security layer

Owns identity, key management, authentication, integrity, and encryption.

### AI layer

Exposes deterministic emergency protocols and optional local LLM inference through an isolated adapter boundary. While abstract Kotlin interface declarations (`InferenceBackend` / `ModelLoader`) exist in the data layer, their adaptation for `llama.cpp` and GGUF execution is currently a proposed architectural interface, not an existing verified implementation.

- **Prototype Architecture:** The initial prototype locks to one on-device model: Qwen3-0.6B (GGUF, Q4_K_M, ~484 MB, Apache 2.0) via a compatible native runtime (`llama.cpp`). No separate router model, simultaneous multiple LLMs, or mixture-of-experts (MoE) models exist in the prototype.
- **Extensible Design:** The proposed AI interface is designed so alternative compatible models, dynamic downloads, model selection, and resource-aware recommendations can be introduced in future releases without modifying core domain or presentation logic.
- **Safety Decoupling:** Deterministic emergency guidance and triage rules function completely independently of LLM inference. LLM output is strictly advisory; emergency classification, SOS creation, and safety-critical guidance never depend exclusively on model generation.

## 4. Network node architecture

### Android phone

Responsibilities:

- User interface.
- SOS creation and receipt.
- Message creation and storage.
- Peer discovery.
- Supported local forwarding.
- Trust and delivery status.
- Offline guidance.

Actual relay capability depends on the phone, Android version, radio API, permissions, and foreground/background execution constraints.

### Portable relay

Responsibilities:

- Wi-Fi and Bluetooth radio connectivity.
- Packet forwarding.
- Store-and-forward buffering.
- Battery and link telemetry.
- Queue status.

### Drone node

Responsibilities:

- Mobile relay.
- Store-and-forward.
- Companion-computer network participation.
- Telemetry.
- Search observation processing.
- Temporary coordination participation.

## 5. Data flows

### 5.1 SOS creation

```mermaid
sequenceDiagram
    participant U as User
    participant UI as Android UI
    participant SOS as SOS Service
    participant DB as Local Storage
    participant NET as Mesh Engine
    participant N as Next Hop

    U->>UI: Confirm SOS
    UI->>SOS: Create event
    SOS->>DB: Persist SOS and packet
    DB-->>SOS: Stored
    SOS->>NET: Submit highest-priority packet
    NET->>N: Forward when link exists
    N-->>NET: Next-hop receipt
    NET->>DB: Update forwarding state
    Note over NET,N: Final delivery requires endpoint acknowledgement
```

### 5.2 DTN behavior

```mermaid
flowchart TD
    A[Message created] --> B[Validate and persist]
    B --> C{Usable next hop?}
    C -- No --> D[Queue durably]
    D --> E[Wait for link/route event]
    E --> C
    C -- Yes --> F[Forward packet]
    F --> G{Next-hop receipt?}
    G -- No --> H[Record failure or retry state]
    H --> E
    G -- Yes --> I[Persist forwarded state]
    I --> J{Destination acknowledgement?}
    J -- Yes --> K[Delivered]
    J -- No --> L[Await later delivery status]
```

### 5.3 Media transfer

Media is represented by metadata and chunks. Each chunk is validated. Transfer state is persisted so that eligible incomplete transfers can resume after a route returns.

## 6. Dependency direction

Preferred dependency direction:

`UI → ViewModel → Domain/Application Service → Repository/Adapter → Data or Platform`

Do not allow:

- UI directly manipulating the Room database.
- A Compose screen owning routing state.
- The LLM controlling network routing.
- Networking controlling flight safety.
- A relay receipt being promoted to final delivery by the presentation layer.

## 7. Interfaces and contracts

The eventual code should define stable interfaces for:

- Peer discovery.
- Link state.
- Transport send/receive.
- Packet validation.
- Routing decision.
- DTN queue operations.
- Identity verification.
- Message encryption/decryption.
- SOS creation/update/cancellation.
- Delivery receipts.
- AI inference.
- Deterministic emergency guidance.
- Drone telemetry and role coordination.

Exact Kotlin interface names must be based on the repository structure and implementation decisions, not invented in advance.

## 8. State ownership

Each logical state must have one authoritative owner.

Examples:

- Durable messages: data/repository layer.
- Current link state: networking subsystem.
- Trust state: security subsystem.
- SOS lifecycle: emergency protocol/domain subsystem.
- AI runtime availability: AI adapter.
- Flight state: flight controller and its validated telemetry.

The UI may derive display state, but must not become the authority.

## 9. Failure isolation

AI initialization failure must not crash the app.

Radio unavailability must not block access to local records.

Loss of a drone coordinator must not stop all reachable communication.

Process death must not erase durable emergency state.

A gateway outage must not disable local MANET/DTN operation.