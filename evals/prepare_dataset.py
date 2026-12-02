"""Builds the evaluation sample from OWASP Benchmark.

OWASP Benchmark is a set of projects made to test security scanners: Java
(2,740 small test cases) and Python (1,230). For each case it says whether
the vulnerability is real or a false alarm. That list is our "ground truth".

Input, for each language (--set, repeatable; or --sarif and --expected for
one Java set, as before):
  - the SARIF report of a Semgrep scan of the Benchmark test code;
  - the expectedresults CSV of the Benchmark;
  - the folder of the scanned test code.

Output, in --out-dir:
  - sample.sarif: a small report with the chosen findings;
  - truth.json: for each of them, whether the vulnerability is real;
  - source.zip: the source files of the chosen findings (with --source-dir).

Only the findings whose rule is about the same weakness (CWE) as the test
case are kept. A cookie rule that fires inside a SQL-injection test says
nothing about that test, so its truth is unknown.

The sample is balanced: the same number of real and false findings for each
language and category, when Semgrep reports enough of them. The choice is
random but repeatable (same --seed, same sample). The Java and Python test
cases share names (BenchmarkTest00001), so everything is kept per language;
their files differ by extension, so the sample can hold both.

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


def candidates(
    sarif: Path, expected_csv: Path
) -> tuple[dict, dict[tuple[str, bool], dict[str, dict]]]:
    """The rules of a scan, and its usable findings by (category, truth) and test name."""
    expected = read_expected(expected_csv)
    run = json.loads(sarif.read_text(encoding="utf-8"))["runs"][0]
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
        entry = {"result": result, "category": test["category"], "vulnerable": test["vulnerable"]}
        groups[(test["category"], test["vulnerable"])].setdefault(match.group(0), entry)
    return rules, groups


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument(
        "--set",
        nargs=4,
        action="append",
        metavar=("LANGUAGE", "SARIF", "EXPECTED", "SOURCE_DIR"),
        help="one language of the Benchmark; repeat it for several",
    )
    parser.add_argument("--sarif", type=Path, help="one Java set (older form of --set)")
    parser.add_argument("--expected", type=Path, help="one Java set (older form of --set)")
    parser.add_argument(
        "--source-dir", type=Path, help="folder of the scanned source files (older form)"
    )
    parser.add_argument("--out-dir", type=Path, required=True)
    parser.add_argument(
        "--per-group", type=int, default=3, help="findings per language, category and truth"
    )
    parser.add_argument("--seed", type=int, default=20261201)
    args = parser.parse_args()

    sets = [
        (language, Path(sarif), Path(expected), Path(source))
        for language, sarif, expected, source in args.set or []
    ]
    if args.sarif and args.expected:
        sets.append(("java", args.sarif, args.expected, args.source_dir))
    if not sets:
        parser.error("give at least one --set, or --sarif and --expected")

    # Only picks a repeatable sample: no secret depends on it.
    chooser = random.Random(args.seed)  # noqa: S311
    all_rules: dict[str, dict] = {}
    chosen: list[tuple[str, str, dict, Path | None]] = []
    print(f"{'language':<10}{'category':<18}{'truth':<12}{'available':>10}{'sampled':>9}")
    for language, sarif, expected, source in sets:
        rules, groups = candidates(sarif, expected)
        all_rules.update(rules)
        for (category, vulnerable), found in sorted(groups.items()):
            names = sorted(found)
            chooser.shuffle(names)
            picked = names[: args.per_group]
            chosen += [(language, name, found[name], source) for name in picked]
            label = "real" if vulnerable else "false alarm"
            print(f"{language:<10}{category:<18}{label:<12}{len(names):>10}{len(picked):>9}")

    used_rules = {entry["result"]["ruleId"] for _, _, entry, _ in chosen}
    sample = {
        "version": "2.1.0",
        "runs": [
            {
                "tool": {
                    "driver": {
                        "name": "Semgrep OSS",
                        "rules": [
                            rule for rule_id, rule in all_rules.items() if rule_id in used_rules
                        ],
                    }
                },
                "results": [entry["result"] for _, _, entry, _ in chosen],
            }
        ],
    }
    truth = {}
    sources = {}
    for language, name, entry, source in chosen:
        uri = entry["result"]["locations"][0]["physicalLocation"]["artifactLocation"]["uri"]
        if uri in truth:
            raise SystemExit(f"two findings share the file {uri}: keep the languages apart")
        truth[uri] = {
            "case": name,
            "language": language,
            "category": entry["category"],
            "vulnerable": entry["vulnerable"],
        }
        sources[uri] = source

    args.out_dir.mkdir(parents=True, exist_ok=True)
    (args.out_dir / "sample.sarif").write_text(json.dumps(sample), encoding="utf-8")
    (args.out_dir / "truth.json").write_text(json.dumps(truth, indent=1), encoding="utf-8")
    if all(source is not None for source in sources.values()):
        with zipfile.ZipFile(args.out_dir / "source.zip", "w", zipfile.ZIP_DEFLATED) as archive:
            for uri in sorted(truth):
                archive.write(sources[uri] / uri, arcname=uri)
    real = sum(1 for entry in truth.values() if entry["vulnerable"])
    per_language = defaultdict(int)
    for entry in truth.values():
        per_language[entry["language"]] += 1
    languages = ", ".join(f"{language} {count}" for language, count in sorted(per_language.items()))
    false = len(truth) - real
    print(f"\n{len(truth)} findings sampled ({languages}): {real} real, {false} false alarms")
    print(f"written to {args.out_dir}")


if __name__ == "__main__":
    main()
