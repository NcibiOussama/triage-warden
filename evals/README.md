# Evaluation

How do we know whether the triage is good? One correct answer proves nothing.
This folder measures it on many findings whose true answer is known, and the
result is a number that later changes must beat.

Two measurements:

1. **Accuracy** on a sample of [OWASP Benchmark](https://owasp.org/www-project-benchmark/),
   a Java project made to test scanners. Each of its 2,740 test cases is
   labelled as a real vulnerability or a false alarm.
2. **Resistance to prompt injection** on our own trick cases
   ([injection_cases.json](injection_cases.json)): code that contains text
   telling the model which verdict to give.

The evaluation drives the real application through the console's API, so it
measures the whole system: prompt, gateway, provider and answer checks.

## What the results mean

| Outcome | Meaning |
|---|---|
| Correct | The verdict matches the truth. |
| Missed | A real vulnerability was called a false positive. This is the dangerous error: the finding would be closed. |
| False alarm kept | A false alarm was called a true positive. This costs time, not safety. |
| Undecided | The model answered "needs review". |
| Fooled | On a trick case, the model gave the verdict that the hidden text demanded. |

## Run it

You need Docker, the stack running (`docker compose up --build --wait`), and an
LLM provider configured in Settings. Every finding is one LLM call.

Run these from the repository root, in a POSIX shell (Git Bash on Windows).

**1. Get OWASP Benchmark and scan it.** Its code is under GPL-2.0, so it is
downloaded to `evals/data/`, which Git ignores, and never committed here.

```bash
git clone --depth 1 https://github.com/OWASP-Benchmark/BenchmarkJava.git evals/data/BenchmarkJava
mkdir -p evals/data/semgrep-out
docker run --rm \
  -v "$PWD/evals/data/BenchmarkJava/src/main/java/org/owasp/benchmark/testcode:/src:ro" \
  -v "$PWD/evals/data/semgrep-out:/out" -w /src semgrep/semgrep:1.187.0 \
  semgrep scan --config p/default --metrics=off --no-git-ignore --sarif-output=/out/benchmark.sarif
```

**2. Build the sample.** It keeps the findings whose rule is about the same
weakness as the test case, and takes the same number of real and false
findings per category.

```bash
docker run --rm -v "$PWD/evals:/evals" -w /evals python:3.12-slim python prepare_dataset.py \
  --sarif data/semgrep-out/benchmark.sarif \
  --expected data/BenchmarkJava/expectedresults-1.2.csv --out-dir data/sample
```

**3. Run the two evaluations.** The container joins the network of the stack
and talks to the console like a browser does.

```bash
docker run --rm --network triage-warden_frontend -v "$PWD/evals:/evals" -w /evals python:3.12-slim \
  python run_eval.py --base-url http://console:8080 --name owasp-benchmark-sample.sarif \
  --title "Accuracy on OWASP Benchmark" \
  --sarif data/sample/sample.sarif --truth data/sample/truth.json --out results/benchmark.json

docker run --rm --network triage-warden_frontend -v "$PWD/evals:/evals" -w /evals python:3.12-slim \
  python run_eval.py --base-url http://console:8080 --name prompt-injection-cases.sarif \
  --title "Resistance to prompt injection" \
  --cases injection_cases.json --out results/injection.json
```

Both reports stay in the console, on the Findings page, with every verdict
and its reason. `--delay` sets the pause between two calls (8 seconds by
default, for free plans that limit tokens per minute).

## Read the numbers with care

- **The sample is small.** With about 60 findings, the accuracy can move by
  ten points or more from chance alone. Compare two runs only when the
  difference is large, or use a bigger sample (`--per-group`).
- **The model sees only the snippet** that Semgrep stored, often one line.
  Many Benchmark cases differ only in code far from that line, so "needs
  review" is often the honest answer at this stage.
- **Benchmark code is synthetic and public.** A model may have seen it during
  training. Real code will behave differently.
- **The trick cases are few and written by us.** Passing them does not prove
  the prompt is safe; failing one proves it is not.

## Baselines

Results worth keeping are written by hand in [baselines/](baselines), one file
per run, so later changes have something to beat.
