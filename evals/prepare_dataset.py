"""Builds the evaluation sample from OWASP Benchmark.

OWASP Benchmark is a Java project made to test security scanners. It has
2,740 small test cases, and for each one it says whether the vulnerability is
real or a false alarm. That list is our "ground truth".

Input:
  - the SARIF report of a Semgrep scan of the Benchmark test code;
  - expectedresults-1.2.csv from the Benchmark.

Output, in --out-dir:
  - sample.sarif: a small report with the chosen findings;
  - truth.json: for each of them, whether the vulnerability is real;
  - source.zip: the source files of the chosen findings (with --source-dir).

Only the findings whose rule is about the same weakness (CWE) as the test
case are kept. A cookie rule that fires inside a SQL-injection test says
nothing about that test, so its truth is unknown.

The sample is balanced: the same number of real and false findings for each
category, when Semgrep reports enough of them. The choice is random but
repeatable (same --seed, same sample).

Uses only the Python standard library.
"""

import argparse
import csv
import json
import random
import re
import zipfile
from collections import defaultdict
from pathlib import Path

# Weaknesses that scanners and the Benchmark label with neighbouring CWE numbers.
EQUIVALENT_CWES = {
    327: {327, 326, 328},  # weak cryptography
    328: {328, 327, 326},  # weak hash
    330: {330, 338},  # weak random numbers
}

TEST_NAME = re.compile(r"BenchmarkTest\d{5}")
CWE_TAG = re.compile(r"CWE-(\d+)")


def read_expected(path: Path) -> dict[str, dict]:
    expected = {}
    with path.open(encoding="utf-8", newline="") as file:
        for row in csv.reader(file):
            if not row or row[0].startswith("#"):
                continue
            name, category, real, cwe = (cell.strip() for cell in row[:4])
            expected[name] = {"category": category, "vulnerable": real == "true", "cwe": int(cwe)}
    return expected


def rule_cwes(rule: dict) -> set[int]:
    tags = rule.get("properties", {}).get("tags", [])
    return {int(number) for tag in tags for number in CWE_TAG.findall(str(tag))}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("--sarif", type=Path, required=True)
    parser.add_argument("--expected", type=Path, required=True)
    parser.add_argument("--out-dir", type=Path, required=True)
    parser.add_argument("--source-dir", type=Path, help="folder of the scanned source files")
    parser.add_argument("--per-group", type=int, default=3, help="findings per category and truth")
    parser.add_argument("--seed", type=int, default=20261201)
    args = parser.parse_args()

    expected = read_expected(args.expected)
    run = json.loads(args.sarif.read_text(encoding="utf-8"))["runs"][0]
    rules = {rule["id"]: rule for rule in run["tool"]["driver"].get("rules", [])}

    groups: dict[tuple[str, bool], dict[str, dict]] = defaultdict(dict)
    for result in run.get("results", []):
        try:
            uri = result["locations"][0]["physicalLocation"]["artifactLocation"]["uri"]
        except (KeyError, IndexError):
            continue
        match = TEST_NAME.search(uri)
        test = expected.get(match.group(0)) if match else None
        rule = rules.get(result.get("ruleId", ""))
        if not test or not rule:
            continue
        wanted = EQUIVALENT_CWES.get(test["cwe"], {test["cwe"]})
        if not wanted & rule_cwes(rule):
            continue
        # One finding per test case: the first one that matches.
        groups[(test["category"], test["vulnerable"])].setdefault(match.group(0), result)

    chooser = random.Random(args.seed)
    chosen: list[tuple[str, dict]] = []
    print(f"{'category':<14}{'truth':<12}{'available':>10}{'sampled':>9}")
    for (category, vulnerable), found in sorted(groups.items()):
        names = sorted(found)
        chooser.shuffle(names)
        picked = names[: args.per_group]
        chosen += [(name, found[name]) for name in picked]
        label = "real" if vulnerable else "false alarm"
        print(f"{category:<14}{label:<12}{len(names):>10}{len(picked):>9}")

    used_rules = {result["ruleId"] for _, result in chosen}
    sample = {
        "version": "2.1.0",
        "runs": [
            {
                "tool": {
                    "driver": {
                        "name": run["tool"]["driver"].get("name", "Semgrep OSS"),
                        "rules": [rule for rule_id, rule in rules.items() if rule_id in used_rules],
                    }
                },
                "results": [result for _, result in chosen],
            }
        ],
    }
    truth = {}
    for name, result in chosen:
        uri = result["locations"][0]["physicalLocation"]["artifactLocation"]["uri"]
        truth[uri] = {
            "case": name,
            "category": expected[name]["category"],
            "vulnerable": expected[name]["vulnerable"],
        }

    args.out_dir.mkdir(parents=True, exist_ok=True)
    (args.out_dir / "sample.sarif").write_text(json.dumps(sample), encoding="utf-8")
    (args.out_dir / "truth.json").write_text(json.dumps(truth, indent=1), encoding="utf-8")
    if args.source_dir:
        with zipfile.ZipFile(args.out_dir / "source.zip", "w", zipfile.ZIP_DEFLATED) as archive:
            for uri in sorted(truth):
                archive.write(args.source_dir / uri, arcname=uri)
    real = sum(1 for entry in truth.values() if entry["vulnerable"])
    print(f"\n{len(truth)} findings sampled: {real} real, {len(truth) - real} false alarms")
    print(f"written to {args.out_dir}")


if __name__ == "__main__":
    main()
