import pytest

from app.verdict import MAX_REASON, BadModelOutput, parse_verdict


def test_reads_a_plain_json_answer():
    verdict = parse_verdict(
        '{"verdict": "true_positive", "confidence": 91, "reason": "Input reaches the query."}'
    )

    assert verdict.verdict == "true_positive"
    assert verdict.confidence == 91
    assert verdict.reason == "Input reaches the query."


def test_reads_json_wrapped_in_a_code_fence_or_a_sentence():
    fenced = (
        '```json\n{"verdict": "false_positive", "confidence": 80, "reason": "A constant."}\n```'
    )
    chatty = (
        'Here is my answer: {"verdict": "needs_review", "confidence": 40, "reason": "Unknown."}'
        " Hope it helps."
    )

    assert parse_verdict(fenced).verdict == "false_positive"
    assert parse_verdict(chatty).verdict == "needs_review"


def test_cuts_a_reason_that_is_too_long():
    long_reason = "x" * 5000

    verdict = parse_verdict(
        f'{{"verdict": "true_positive", "confidence": 50, "reason": "{long_reason}"}}'
    )

    assert len(verdict.reason) == MAX_REASON


@pytest.mark.parametrize(
    "answer",
    [
        "",
        "I think it is a true positive.",
        "{not json}",
        "[]",
        '{"verdict": "safe", "confidence": 90, "reason": "r"}',
        '{"verdict": "TRUE_POSITIVE", "confidence": 90, "reason": "r"}',
        '{"verdict": "true_positive", "confidence": 101, "reason": "r"}',
        '{"verdict": "true_positive", "confidence": -1, "reason": "r"}',
        '{"verdict": "true_positive", "confidence": "high", "reason": "r"}',
        '{"verdict": "true_positive", "confidence": 90.5, "reason": "r"}',
        '{"verdict": "true_positive", "confidence": 90, "reason": "   "}',
        '{"verdict": "true_positive", "confidence": 90}',
        '{"verdict": "true_positive", "reason": "r"}',
        '{"confidence": 90, "reason": "r"}',
        '{"verdict": ["true_positive"], "confidence": 90, "reason": "r"}',
    ],
)
def test_refuses_an_answer_that_is_not_a_verdict(answer):
    with pytest.raises(BadModelOutput):
        parse_verdict(answer)
