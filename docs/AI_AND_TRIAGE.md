# ECHO-NET Offline AI and Emergency Guidance Specification

## 1. AI architecture

ECHO-NET uses a hybrid emergency-guidance design:

1. A deterministic rule-based emergency engine and reviewed protocol system.
2. An optional small local language model for natural-language assistance.

The deterministic system must remain usable without the LLM.

The LLM must not be a dependency for SOS creation, network operation, message delivery, or access to reviewed emergency guidance.

## 2. Prototype model selection: Qwen3-0.6B

For the initial ECHO-NET prototype, one fixed local LLM is selected:

- **Model:** Qwen3-0.6B
- **Official Repository:** https://huggingface.co/Qwen/Qwen3-0.6B
- **Deployment Format:** GGUF
- **Prototype Quantization:** Q4_K_M
- **Expected Model File Size:** Approximately 484 MB (exact size depends on the selected GGUF artifact).
- **License:** Apache 2.0
- **Status:** Sole on-device generative language model for the initial prototype.

### Model File Size vs Runtime Memory

The on-device model file MUST remain below 2 GB. At ~484 MB, Qwen3-0.6B Q4_K_M is comfortably within this hard ceiling.

However, the team must strictly distinguish:
- Model artifact file size on disk (~484 MB).
- Actual runtime RAM consumption (weights, KV cache, context window buffers, runtime allocations).
- Model loading time (cold vs warm).
- Inference latency and time-to-first-token (TTFT).
- CPU/NPU usage, battery drain, and thermal dissipation.
- Storage footprint and device compatibility across Android hardware.

### Prototype Inference Behavior

- **Purpose:** Use the model exclusively for lightweight natural-language assistance and non-critical conversational support.
- **Inference Mode:** Prefer non-thinking inference mode for ordinary interactions to reduce unnecessary computation, latency, and response length. Enforcing Qwen3 non-thinking mode with `llama.cpp` requires configuring an appropriate chat template (such as selecting or supplying a chat template that suppresses `<think>` blocks); do not assume the Transformers `enable_thinking=False` setting works directly in `llama.cpp`.
- **Bounded Context:** Configure a bounded context window of approximately 4096 tokens, with a short, bounded output limit (both configurable).
- **Architecture Simplicity:** Do not introduce a separate AI router model, multiple simultaneous LLMs, mixture-of-experts (MoE) architectures, or large models in the prototype.
- **Strict Separation:** Deterministic emergency rules, triage classification, and verified offline emergency protocols operate completely independently of the LLM. Critical medical guidance, emergency classification, and safety-critical actions must NEVER depend exclusively on generated model responses.

## 3. Historical decisions and future model expansion

### Historical Superseded Models
Earlier project discussions explored:
- Qwen 3:14B with 4-bit quantization (~8.5–9 GB VRAM).
- A 3B router combined with a 35B model in a mixture-of-experts concept.
- Development-time assistant models (e.g. Qwen 3:14B or MiniMax-M2.5).

These are not on-device application models. They are incompatible with mobile resource limits and are formally superseded.

### Future Model Expansion Strategy
The system must be designed around an extensible interface (`InferenceBackend` / `ModelLoader`) so compatible alternative models can be evaluated or added in future releases. Note that while `InferenceBackend` and `ModelLoader` exist as abstract interface definitions in the Kotlin codebase, their use with `llama.cpp` and GGUF represents a proposed architectural interface, not an existing verified implementation.

Future post-prototype capabilities may include:
- Model availability and hardware compatibility checks.
- Downloading additional or updated models over local networks or gateways.
- User selection between supported installed models.
- Device-resource-aware model recommendations based on RAM/hardware capabilities.

**Prototype Boundary:** Do not implement model switching, dynamic model downloads, model catalogues, or multi-model execution in the initial prototype. The prototype must operate with exactly one selected default model: Qwen3-0.6B GGUF Q4_K_M.

## 4. Runtime isolation and inference backend

AI must be behind an adapter or equivalent boundary (`InferenceBackend`).

The existing codebase contains an initial MediaPipe GenAI implementation designed for `.task` bundles. Because the selected prototype model is in GGUF format (Qwen3-0.6B Q4_K_M), `llama.cpp` is the designated compatible integrated runtime for GGUF execution.

Before implementation:
- Inspect the existing Android AI inference implementation (`InferenceBackend`, `LlmInferenceService`, `ModelRepository`). Recognize that `InferenceBackend` and `ModelLoader` exist as abstract Kotlin interface declarations, but a `llama.cpp` GGUF backend implementing them is a proposed architectural integration, not an existing verified implementation.
- Verify GGUF compatibility and model chat template handling in `llama.cpp`. Enforcing Qwen3 non-thinking mode in `llama.cpp` requires an appropriate chat template; do not assume the Transformers `enable_thinking=False` flag operates directly in `llama.cpp`.
- Verify Android ABI support through actual builds; do not claim ABI support without build evidence.
- Do not replace an existing working runtime or introduce another inference framework without evidence that it is necessary.
- Distinguish artifact file size from active runtime memory usage.

Failure to load a native inference library must not crash application startup or the rest of the app.

The application must handle:

- Native library unavailable.
- ABI mismatch.
- Unsupported device.
- Model missing.
- Model file corrupted.
- Insufficient memory.
- Inference timeout.
- Runtime exception.
- User disabling AI.
- Device entering low-resource conditions.

AI status must be observable and accurate.

Do not initialize an expensive native model simply because an unrelated screen or service is created.

## 5. Lite Mode and degraded operation

Earlier project material proposed Lite Mode for older or low-spec devices.

The current under-2-GB model limit does not guarantee that every phone can run the model.

If AI cannot run:

- SOS remains available.
- Messaging remains available.
- Peer discovery remains available where supported.
- Reviewed emergency guidance remains available.
- Local records remain accessible.
- The UI reports AI unavailability.
- The networking system continues independently.

## 6. Deterministic emergency engine

The reviewed emergency engine should handle structured, step-by-step emergency guidance.

Previously discussed protocol categories include:

- CPR.
- Bleeding.
- Burns.
- Fractures.
- Shock.
- General emergency survival guidance.
- Water purification and disaster survival information.

The exact medical content must be reviewed and sourced by an appropriate process. This document does not authorize unreviewed medical instructions.

## 7. Finite-state-machine guidance

The original project discussion includes finite-state-machine (FSM) behavior for step-by-step emergency protocols.

An emergency protocol should have:

- Protocol identifier.
- Entry conditions.
- Step sequence.
- User response or confirmation where needed.
- Safe next-step transitions.
- Exit conditions.
- Escalation or stop conditions.
- Reviewed content version.

The implementation must not allow an LLM to arbitrarily invent FSM steps or change the safety logic of a reviewed protocol.

## 8. Emergency detection versus informational questions

The application must distinguish a real emergency report from a user asking an educational question.

Examples:

- "How do I stop bleeding?" may be informational.
- "I am bleeding heavily and need help" may indicate an actual emergency.
- "How fast can I purify water?" is not a medical emergency.
- A word such as "scared", "lost", "cut", or "fast" alone must not automatically create an SOS.

The user must remain in control of creating an SOS unless a separately approved policy explicitly defines another behavior.

False-positive emergency triggers must be tested.

## 9. AI conversational behavior

The local model (Qwen3-0.6B Q4_K_M) provides lightweight natural-language assistance and produces concise explanations based on available local information.

It must:

- Prefer non-thinking inference mode for ordinary interactions to reduce unnecessary computation, latency, and response length. Enforce this via an appropriate chat template in `llama.cpp` (do not assume Transformers `enable_thinking=False` works directly).
- Operate within bounded context limits (~4096 tokens) with a short output limit (configurable).
- Communicate uncertainty clearly.
- Avoid fabricated locations and resources.
- Avoid claiming a responder has received or acted on an SOS without evidence.
- Avoid presenting its output as verified medical diagnosis; critical medical guidance, emergency classification, and safety-critical actions must NEVER depend exclusively on generated model responses.
- Avoid delaying access to deterministic guidance.
- Degrade gracefully when unavailable.

## 10. Offline guidance

Reviewed emergency protocols must be stored locally and accessible without internet.

The system should support concise instructions, clear step progression, and accessible interaction.

Multilingual guidance and offline text-to-speech were discussed as desired directions. Exact languages and speech assets remain OPEN.

## 11. Medical and safety presentation

The original project discussed a medical disclaimer preceding generated output.

The final wording and legal review are OPEN.

A disclaimer is not a substitute for reviewed medical content, safe guidance design, or professional review.

## 12. Verification

Test:

- Model file size verification: Qwen3-0.6B GGUF Q4_K_M (~484 MB, well below 2 GB limit).
- Offline inference without internet or mesh connectivity.
- Response latency and TTFT under bounded context (~4096 tokens) and non-thinking mode.
- Runtime RAM consumption measurement on target Android devices (heap and native allocations).
- Native library loading and ABI compatibility (`llama.cpp` / GGUF).
- Graceful degradation and UI status when model is missing, corrupt, or unsupported.
- Independent operation of deterministic emergency protocols without AI model loaded.
- False-positive emergency detection prevention (conversational questions vs actual SOS).
- Battery drain, thermal behavior, and power throttling during sustained inference.
- Process death and memory-pressure recovery.