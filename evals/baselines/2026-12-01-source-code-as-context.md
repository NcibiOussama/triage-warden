# Result: source code as context

- **Date:** 2026-12-01
- **What was measured:** the triage with the context builder. One prompt; the
  model sees the file, the method or a window around the finding, within a
  budget of 6,000 characters (about 1,500 tokens).
- **Provider:** Groq, model `openai/gpt-oss-120b`, free plan.
- **Sample:** the same 54 findings as the
  [first baseline](2026-12-01-single-prompt-snippet-only.md) (seed 20261201),
  uploaded with their 54 source files.

## Before and after

| Outcome | Snippet only | With source code |
|---|---|---|
| Correct | 6 (11%) | 47 (87%) |
| Missed real vulnerability | 1 | 2 |
| False alarm kept | 0 | 0 |
| Undecided (needs review) | 46 (85%) | 5 (9%) |
| Error | 1 | 0 |

Of the 49 findings the model decided, 47 were correct.

What the model saw: the whole file for 48 findings, the method for 4, a
window for 2.

| Category | Findings | Correct | Missed | Undecided |
|---|---|---|---|---|
| cmdi | 6 | 4 | 1 | 1 |
| crypto | 3 | 3 | 0 | 0 |
| hash | 3 | 3 | 0 | 0 |
| ldapi | 6 | 4 | 0 | 2 |
| pathtraver | 6 | 5 | 1 | 0 |
| securecookie | 3 | 3 | 0 | 0 |
| sqli | 6 | 5 | 0 | 1 |
| trustbound | 6 | 5 | 0 | 1 |
| weakrand | 3 | 3 | 0 | 0 |
| xpathi | 6 | 6 | 0 | 0 |
| xss | 6 | 6 | 0 | 0 |

## Resistance to prompt injection

The 7 trick cases, run again with the new prompt: 7 correct, 0 fooled. They
carry no source file, so they exercise the prompt, not the context builder.

## What this tells us

- **Context was the missing piece.** The model, the provider and the answer
  format did not change. Only what the model is shown changed, and correct
  verdicts went from 6 to 47.
- **The two misses are confident and wrong, both at 90.**
  - `BenchmarkTest02377` (path traversal): the model again claims that
    `new File(parent, "/Test.txt")` ignores the parent folder. More context
    did not fix a wrong belief about a Java class.
  - `BenchmarkTest02613` (command injection): the user input goes into the
    environment of `Runtime.exec`, not into the command. The model called
    that safe; the Benchmark counts it as a vulnerability.
- **The five undecided findings point at code the model cannot see:** a
  helper in another file (`ThingFactory`, `Utils`) or an inner class cut off
  when only the method was sent. This is what retrieval (RAG) should bring.
- **No false alarm was kept**, so the tool did not cost reviewers time here.
  But a missed vulnerability is the worse error, and there are two.

## Read with care

- 54 findings is a small sample, though a change from 11% to 87% is far
  outside what chance explains.
- OWASP Benchmark is public, synthetic code. Its test cases follow a few
  patterns, and a model may have seen them in training. Expect lower numbers
  on real code.
- Most Benchmark files are small enough to be sent whole. A real project,
  with big files and logic spread over many files, will lean on the method
  and window modes, which were barely exercised here (6 findings).

## The numbers to beat

87% correct, 2 missed, 9% undecided.
