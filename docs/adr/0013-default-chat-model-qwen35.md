# ADR-0013: Default chat model is qwen3.5:2b-q4_K_M, profiles shifted one size down
- Status: Accepted · Date: 2026-09-23 · Supersedes the model choice of [ADR-0004](0004-local-llm-ollama.md)

## Context
ADR-0004 pinned `qwen3:4b` (~2.6 GB) as the `small` profile model for the GTX 1650 with 4 GB VRAM. Two things were
wrong with that by the time S0-07 was implemented:

1. The machine has the newer **Qwen 3.5** family installed (`4b`, `9b`, `27b`) and no `qwen3:4b`. That family has no
   1.7 B member at all: the sizes are 0.8b, 2b, 4b, 9b, 27b, 35b, 122b.
2. **A 4 B model at Q4 does not fit 4 GB of VRAM.** Measured with `ollama ps` during the S0-07 smoke test:

   | Model | Size | Context | Placement |
   |---|---|---|---|
   | `qwen3.5:4b` | 3.7 GB | 8192 | 46 % CPU / 54 % GPU |
   | `qwen3.5:4b` | 3.7 GB | 4096 | 44 % CPU / 56 % GPU |
   | `qwen3.5:2b-q4_K_M` | 1.9 GB (1.7 GB resident) | 8192 | **100 % GPU** |

   Reducing the context (the fix docs/05 suggests) does not help, because the weights alone exceed the usable VRAM.
   Partial offload roughly halves throughput, which directly threatens the nightly batch assumption in docs/04 and
   risk R1.

The rest of ADR-0004 — local Ollama only, Spring AI, no cloud LLM, everything through `LlmGateway` — is unchanged.

## Decision
The profile map moves one model size down, so the default profile fits entirely on the GPU:

| Profile | Hardware | Chat model |
|---|---|---|
| `tiny` | CPU only | `qwen3.5:0.8b` |
| **`small` (default)** | **GTX 1650 4 GB** | **`qwen3.5:2b-q4_K_M`** |
| `medium` | 8–12 GB VRAM (or 4 GB with CPU offload) | `qwen3.5:4b` |
| `large` | 16 GB+ VRAM | `qwen3.5:9b` |

`nomic-embed-text` (768 dimensions) stays the embedding model in every profile, because the `vector(768)` column in
doc 07 depends on it. It occupies 323 MB and runs 100 % on GPU.

`qwen3.5:4b` remains one config change away (`LEADLENS_LLM_PROFILE=medium`) whenever quality matters more than speed,
for example when re-running `extractionEval`.

## Alternatives considered
- **Keep 4 B as the default and accept ~45 % CPU offload.** Better extraction quality, but roughly half the throughput
  on the machine the product is built for, and the S0-07 acceptance criterion explicitly wanted 100 % GPU.
- **Pull `qwen3:4b` to match ADR-0004 literally.** A download of an older model that suffers the same VRAM problem.

## Consequences
- Extraction quality on the golden set is **unverified** at 1.7 B. S1-08 must measure it with `extractionEval` against
  the doc 01 targets (≥ 85 % at v0.1, ≥ 90 % at v1.0). If 1.7 B misses them, the options in order are: `medium` on this
  GPU with CPU offload, a longer nightly batch, or the GPU upgrade already priced in risk R1.
- The throughput figures in docs/04 are estimates from the old model line and should be re-measured in S1-08.
- Model names stay configuration only, so switching profiles never needs a code change.
