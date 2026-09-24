# ADR-0004: Local LLM via Ollama and Spring AI; default model qwen3:4b
- Status: Accepted · Date: 2026-09-22 (model choice superseded by ADR-0013)
## Context
Privacy and cost goals rule out cloud LLMs. The hardware is a GTX 1650 with 4 GB VRAM.
## Decision
Run Ollama natively on Windows and access it through Spring AI 2.0 `ChatClient` with structured output. The default profile `small` uses `qwen3:4b` for chat/extraction and `nomic-embed-text` (768-d) for embeddings. Profiles `tiny/medium/large` switch models by config only. Everything goes through `LlmGateway`.
## Alternatives considered
LM Studio (GUI-first), llama.cpp server (more manual work), vLLM (does not fit 4 GB), cloud APIs (excluded by the goal).
## Consequences
Throughput is limited (see doc 04), hence the rules-first design and nightly batches. The model choice is revisited when the GPU is upgraded.
