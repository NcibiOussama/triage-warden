"""Reads and checks the answer of the model.

The answer is text written by a model. It is treated like any outside input:
it must be one JSON object with exactly the expected values, or it is refused.
"""

import json
from typing import Literal

from pydantic import BaseModel, Field, ValidationError, field_validator

MAX_REASON = 1000


class BadModelOutput(Exception):
    """The model did not answer in the expected format."""


class Verdict(BaseModel):
    verdict: Literal["true_positive", "false_positive", "needs_review"]
    confidence: int = Field(ge=0, le=100)
    reason: str = Field(min_length=1)

    @field_validator("reason")
    @classmethod
    def clean_reason(cls, value: str) -> str:
        value = value.strip()
        if not value:
            raise ValueError("empty reason")
        return value[:MAX_REASON]


def parse_verdict(text: str) -> Verdict:
    """Finds the JSON object in the answer and checks it.

    Some models wrap the JSON in a code fence or add a sentence around it, so
    we take what is between the first "{" and the last "}".
    """
    start = text.find("{")
    end = text.rfind("}")
    if start == -1 or end <= start:
        raise BadModelOutput("no JSON object")
    try:
        data = json.loads(text[start : end + 1])
        return Verdict.model_validate(data, strict=True)
    except (json.JSONDecodeError, ValidationError) as error:
        raise BadModelOutput(str(error)) from error
