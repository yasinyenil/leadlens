# ADR-0010: Rules first, LLM second, human review last
- Status: Accepted · Date: 2026-09-22
## Context
The LLM is the scarcest resource (4 GB VRAM) and can hallucinate.
## Decision
Deterministic extractors run first. The LLM only fills fields rules cannot find, and its output is validated in Java (formats, checksums, literal occurrence in the source text). Low-confidence items go to review queues. Prompt changes must pass `extractionEval`.
## Consequences
Faster, more accurate and explainable. There is more code to maintain in `extraction.rules`.
