# Prompt: implement a story

Copy into a new Claude Code session, replacing the ID:

```
Implement story S0-02 from docs/13-roadmap-backlog.md.
Follow CLAUDE.md strictly. Before coding: restate the acceptance criteria, list the files
you will create or change, and point out anything in the docs that is ambiguous for this story
(if something is ambiguous, choose the option most consistent with the ADRs and note it in the PR).
Explain each Java/Spring concept you use for the first time with a one-line .NET analogy.
Run the tests you can run in this environment. Finish by ticking the ACs in the backlog doc,
committing with a Conventional Commit message and opening a PR using the template.
```

# Prompt: first session (bootstrap Phase 0)
```
Read CLAUDE.md and all files in docs/ (including ADRs). Summarise the architecture back to me
in 10 bullet points and list any contradictions between the documents. Do not write code yet.
```

# Prompt: learning review
```
Walk me through the code of <module> as if I were a senior .NET developer new to Java/Spring.
Map each concept to its .NET equivalent, and point out idiomatic Java I should learn from it.
```
