from typing import Annotated

from fastapi import Depends, FastAPI
from fastapi.responses import JSONResponse
from pydantic import BaseModel, ConfigDict, Field
from pydantic.alias_generators import to_camel

from app.context import build_context
from app.gateway import GatewayError, LlmGateway
from app.prompt import build_prompt
from app.verdict import BadModelOutput, Verdict, parse_verdict

VERSION = "0.3.0"

# A verdict is a small JSON object: it does not need a long answer.
MAX_OUTPUT_TOKENS = 1024

app = FastAPI(title="Triage Warden agent runtime", version=VERSION)


class Health(BaseModel):
    status: str
    version: str


class WebRequest(BaseModel):
    """Roadmap B8: what a dynamic scanner (ZAP) sent and saw. Text from the report."""

    method: str | None = Field(default=None, max_length=10)
    url: str | None = Field(default=None, max_length=2000)
    param: str | None = Field(default=None, max_length=300)
    attack: str | None = Field(default=None, max_length=2000)
    evidence: str | None = Field(default=None, max_length=2000)


class TriageRequest(BaseModel):
    """One finding to triage. The control plane sends the names in camelCase."""

    model_config = ConfigDict(alias_generator=to_camel, populate_by_name=True)

    session_token: str = Field(min_length=1, max_length=200)
    language: str = Field(default="en", max_length=5)
    rule_id: str = Field(min_length=1, max_length=300)
    message: str = Field(default="", max_length=2000)
    severity: str = Field(default="", max_length=16)
    file_path: str | None = Field(default=None, max_length=1000)
    start_line: int | None = Field(default=None, ge=1)
    end_line: int | None = Field(default=None, ge=1)
    snippet: str | None = Field(default=None, max_length=4000)
    # The whole source file, when it was uploaded with the report.
    source_content: str | None = Field(default=None, max_length=600_000)
    # Roadmap B7: the theme item the scan looked for, and what to check for it.
    # Written by Triage Warden from its own lists, never taken from the report.
    focus: str | None = Field(default=None, max_length=200)
    checklist: list[Annotated[str, Field(max_length=300)]] = Field(
        default_factory=list, max_length=10
    )
    # Roadmap B8: the request of a dynamic scan; None for a code scan.
    web: WebRequest | None = None


class TriageResponse(Verdict):
    """The verdict, plus what the model was shown to reach it."""

    model_config = ConfigDict(alias_generator=to_camel, populate_by_name=True)

    context_kind: str
    context_lines: int


_gateway = LlmGateway()


def get_gateway() -> LlmGateway:
    return _gateway


@app.get("/health")
def health() -> Health:
    return Health(status="ok", version=VERSION)


@app.post("/triage", response_model=TriageResponse)
def triage(request: TriageRequest, gateway: Annotated[LlmGateway, Depends(get_gateway)]):
    context = build_context(
        source=request.source_content,
        start_line=request.start_line,
        end_line=request.end_line,
        snippet=request.snippet,
    )
    prompt = build_prompt(
        rule_id=request.rule_id,
        message=request.message,
        severity=request.severity,
        file_path=request.file_path,
        start_line=request.start_line,
        context=context,
        language=request.language,
        focus=request.focus,
        checklist=request.checklist,
        web=request.web.model_dump() if request.web else None,
    )
    try:
        answer = gateway.complete(
            session_token=request.session_token,
            system=prompt.system,
            user=prompt.user,
            max_output_tokens=MAX_OUTPUT_TOKENS,
        )
        verdict = parse_verdict(answer)
        return TriageResponse(
            **verdict.model_dump(), context_kind=context.kind, context_lines=context.lines
        )
    except GatewayError as error:
        return JSONResponse(status_code=502, content={"code": error.code})
    except BadModelOutput:
        # The raw answer is not sent back: it is untrusted text.
        return JSONResponse(status_code=502, content={"code": "bad_model_output"})
