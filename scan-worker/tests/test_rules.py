"""Our own Opengrep rules (roadmap B7b).

The image build runs ``opengrep test`` on them. These checks make sure each
rule file is complete: a code file to test it with, and the CWE and OWASP
tags that Triage Warden groups findings by.
"""

import re
from pathlib import Path

import pytest

RULES = Path(__file__).parent.parent / "rules"
RULE_FILES = sorted(RULES.glob("*/*.yml"))
CODE = {"python": ".py", "javascript": ".js"}


def test_there_are_rules_for_each_language():
    assert {path.parent.name for path in RULE_FILES} == set(CODE)


@pytest.mark.parametrize("rule", RULE_FILES, ids=lambda path: f"{path.parent.name}/{path.stem}")
def test_each_rule_has_tests_and_tags(rule):
    text = rule.read_text(encoding="utf-8")
    ids = re.findall(r"^\s+- id: (\S+)$", text, re.MULTILINE)
    code = rule.with_suffix(CODE[rule.parent.name])

    assert ids
    assert code.exists(), f"no test code for {rule.name}"
    tests = code.read_text(encoding="utf-8")
    for rule_id in ids:
        # At least one line that must be found and one that must not.
        assert f"ruleid: {rule_id}" in tests
        assert f"ok: {rule_id}" in tests
    assert text.count('cwe: "CWE-') == len(ids)
    assert len(re.findall(r'- "LLM\d\d:2025-', text)) == len(ids)
    assert text.startswith("# Triage Warden rule (MIT)")
