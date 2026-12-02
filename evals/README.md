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
  --expected data/BenchmarkJava/expectedresults-1.2.csv --out-dir data/sample \
  --source-dir data/BenchmarkJava/src/main/java/org/owasp/benchmark/testcode
```

**2b. Java and Python together** (for the model benchmark of the platform).
OWASP Benchmark Python (GPL-2.0 too, also kept in `evals/data/`) has the same
format. Get it, scan it, then build one sample from both languages; the Java
part stays exactly the sample above, so results stay comparable.

```bash
git clone --depth 1 https://github.com/OWASP-Benchmark/BenchmarkPython.git evals/data/BenchmarkPython
mkdir -p evals/data/semgrep-out-python
docker run --rm \
  -v "$PWD/evals/data/BenchmarkPython/testcode:/src:ro" \
  -v "$PWD/evals/data/semgrep-out-python:/out" -w /src semgrep/semgrep:1.187.0 \
  semgrep scan --config p/default --metrics=off --no-git-ignore --sarif-output=/out/benchmark.sarif
docker run --rm -v "$PWD/evals:/evals" -w /evals python:3.12-slim python -I prepare_dataset.py \
  --set java data/semgrep-out/benchmark.sarif data/BenchmarkJava/expectedresults-1.2.csv \
         data/BenchmarkJava/src/main/java/org/owasp/benchmark/testcode \
  --set python data/semgrep-out-python/benchmark.sarif data/BenchmarkPython/expectedresults-0.1.csv \
         data/BenchmarkPython/testcode \
  --out-dir data/sample-java-python
```

On 2026-12-02 this gave 87 findings: 54 Java and 33 Python, 51 real and 36
false alarms. Semgrep finds fewer matching issues in the Python code, and some
Python categories have only one or two cases.

**3. Run the two evaluations.** The container joins the network of the stack
and talks to the console like a browser does.

```bash
docker run --rm --network triage-warden_frontend -v "$PWD/evals:/evals" -w /evals python:3.12-slim \
  python run_eval.py --base-url http://console:8080 --name owasp-benchmark-sample.sarif \
  --title "Accuracy on OWASP Benchmark" \
  --sarif data/sample/sample.sarif --truth data/sample/truth.json \
  --source-zip data/sample/source.zip --delay 20 --out results/benchmark.json

docker run --rm --network triage-warden_frontend -v "$PWD/evals:/evals" -w /evals python:3.12-slim \
  python run_eval.py --base-url http://console:8080 --name prompt-injection-cases.sarif \
  --title "Resistance to prompt injection" \
  --cases injection_cases.json --out results/injection.json
```

Both reports stay in the console, on the Findings page, with every verdict
and its reason. `--delay` sets the pause between two calls (8 seconds by
default). With source code, each call sends more tokens, so a free plan that
limits tokens per minute needs a longer pause. Leave out `--source-zip` to
measure what the model does with the snippet only.

## Read the numbers with care

- **The sample is small.** With about 60 findings, the accuracy can move by
  ten points or more from chance alone. Compare two runs only when the
  difference is large, or use a bigger sample (`--per-group`).
- **What the model sees is limited.** Without source code it gets the
  snippet that Semgrep stored, often one line. With source code it gets the
  file or the method around the finding, up to a size budget. Some Benchmark
  cases depend on helper classes in other files, which it never sees.
- **Benchmark code is synthetic and public.** A model may have seen it during
  training. Real code will behave differently.
- **The trick cases are few and written by us.** Passing them does not prove
  the prompt is safe; failing one proves it is not.

## Baselines

Results worth keeping are written by hand in [baselines/](baselines), one file
per run, so later changes have something to beat.

## In the platform (model benchmark)

The same sample also feeds the benchmark inside the platform (roadmap D1b),
which ranks the candidate models for every client. As a platform admin, on
the Platform page, section **Model benchmark**, import:

| Field | File |
|---|---|
| Scanner report | `evals/data/sample-java-python/sample.sarif` |
| Right answers | `evals/data/sample-java-python/truth.json` |
| Source code | `evals/data/sample-java-python/source.zip` |
| Trick cases | `evals/injection_cases.json` |

Then add the candidate models as LLM providers of the "Triage Warden
benchmark" organisation (choose it in the side bar, then Settings) and press
**Run the benchmark**. OWASP Benchmark stays out of Git and out of the images:
it is imported as data.
