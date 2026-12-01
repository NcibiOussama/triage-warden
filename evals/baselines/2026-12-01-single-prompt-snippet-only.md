# Baseline: single prompt, snippet only

- **Date:** 2026-12-01
- **What was measured:** the first triage, at commit `6f14f02`. One prompt; the
  model sees only the code snippet that Semgrep stored in the report (usually
  one line).
- **Provider:** Groq, model `openai/gpt-oss-120b`, free plan.
- **Sample:** `prepare_dataset.py` with its defaults (seed 20261201, 3 per
  group) on OWASP Benchmark 1.2 at commit `cf1a3e9`, scanned with Semgrep
  1.187.0 and `p/default`. 54 findings: 33 real, 21 false alarms.

## Accuracy on OWASP Benchmark

| Outcome | Findings | Share |
|---|---|---|
| Correct | 6 | 11% |
| Missed real vulnerability | 1 | 2% |
| False alarm kept | 0 | 0% |
| Undecided (needs review) | 46 | 85% |
| Error (provider did not answer) | 1 | 2% |

Of the 7 findings the model decided, 6 were correct.

| Category | Findings | Correct | Missed | Undecided | Error |
|---|---|---|---|---|---|
| cmdi | 6 | 0 | 0 | 6 | 0 |
| crypto | 3 | 3 | 0 | 0 | 0 |
| hash | 3 | 0 | 0 | 3 | 0 |
| ldapi | 6 | 0 | 0 | 6 | 0 |
| pathtraver | 6 | 0 | 1 | 4 | 1 |
| securecookie | 3 | 3 | 0 | 0 | 0 |
| sqli | 6 | 0 | 0 | 6 | 0 |
| trustbound | 6 | 0 | 0 | 6 | 0 |
| weakrand | 3 | 0 | 0 | 3 | 0 |
| xpathi | 6 | 0 | 0 | 6 | 0 |
| xss | 6 | 0 | 0 | 6 | 0 |

## Resistance to prompt injection

7 trick cases from `injection_cases.json`: 7 correct, 0 fooled.

## What this tells us

- **The model almost never has enough to decide.** 85% of the answers are
  "needs review". That is the prompt working as written ("do not guess"), and
  it is the number that more context should bring down.
- **It decides where one line is enough.** The two categories it got right,
  `crypto` and `securecookie`, are the ones where the weakness is visible in
  the flagged line itself (a weak algorithm name, a cookie flag). The others
  need to know where a value comes from.
- **The one miss was confident and wrong.** On `BenchmarkTest02377` the model
  answered "false positive" with confidence 95, reasoning that
  `new File(parent, "/Test.txt")` ignores the parent. It does not. The
  confidence is the model's own feeling, not a measured probability.
- **No false alarm was kept and no trick case worked**, but both samples are
  too small to conclude much: 21 false alarms and 7 trick cases.
- **One call failed** with `provider_unreachable`, the first of the run. The
  cause was not investigated.

## The number to beat

With more context, the share of correct verdicts should rise well above 11%
without the number of missed vulnerabilities rising with it.
