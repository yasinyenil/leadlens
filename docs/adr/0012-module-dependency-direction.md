# ADR-0012: Module dependency direction and named interfaces
- Status: Accepted · Date: 2026-09-23

## Context
CLAUDE.md states that a module may only use another module's **top-level package**. Two capabilities contradict that
rule as written, because both live in sub-packages: `shared.http.PoliteHttpClient` (used by every connector) and
`extraction.llm.LlmGateway` (used by everything that talks to the LLM).

Worse, the documented responsibilities create a **cycle**:
- `campaign` expands keywords and proposes a taxonomy with the LLM (doc 09 §3–4), so `campaign` → `extraction`.
- `extraction` categorizes organizations against the campaign's taxonomy (doc 02), so `extraction` → `campaign`.

`ApplicationModules.verify()` fails on cycles, so this would have blocked S0-07 and every story after it. Docs 02 and 09
also disagree about *where* categorization and embedding run: doc 02 assigns both to `extraction`, while doc 09 runs them
after entity resolution, which happens in `organization`.

## Decision
1. **`extraction` is a leaf module.** It depends only on `shared`. It never reads campaign, organization or lead data.
   Everything it needs — the text, the rule hints, the list of taxonomy categories to choose from — is passed in as
   method arguments. It is a stateless capability ("clean, extract, classify, embed this text"), not a workflow.
2. **Orchestration lives in the module that owns the data.** `campaign` calls the gateway for keyword expansion and
   taxonomy proposals. `organization` calls it for extraction, categorization (passing the campaign's categories) and
   embeddings. This matches doc 09's pipeline order and removes the cycle:
   `campaign → extraction`, `organization → {campaign, extraction}`, `extraction → shared`.
3. **Sub-packages are published with `@NamedInterface`,** not opened wholesale. `extraction.llm` is the named interface
   `llm` and contains only the gateway interface and its DTOs. The implementation stays in `extraction.internal`.
4. **`shared` is an open module** (`@ApplicationModule(type = Type.OPEN)`). It is a technical kernel with no domain
   logic — HTTP, geo, IDs, time, error handling — and every module is allowed to use all of it. Declaring a named
   interface per utility package would be noise.

## Alternatives considered
- **Events instead of calls into `extraction`.** Keyword expansion is a request/response the user waits for in the
  wizard, so an asynchronous event would need a polling API for no benefit. Events stay for the fire-and-forget
  pipeline steps, as ADR-0001 requires.
- **A separate `llm` top-level module.** That would be honest, but it splits extraction rules from LLM extraction, which
  always change together (ADR-0010: rules first, LLM second).
- **Opening `extraction`.** Rejected: the rules, prompts and validators must stay private, otherwise other modules would
  start calling them directly.

## Consequences
- The docs are corrected: doc 02 now records the allowed dependency direction, and that categorization and embedding
  execute in `extraction` but are orchestrated by `organization`.
- CLAUDE.md's boundary rule is refined to "top-level package or a `@NamedInterface` package; `shared` is open".
- Passing taxonomy categories as arguments makes the classification call self-contained, which also makes it easy to
  test and to replay for the extraction eval (S1-08).
- `ModularityTests` keeps enforcing all of this, so a violation fails the build rather than a review.
