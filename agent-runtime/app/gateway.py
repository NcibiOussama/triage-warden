"""Asks the control plane to call the LLM.

This service has no API key and no access to the internet. It sends the
prompt to the LLM gateway of the control plane, with the session token that
the control plane gave it for this job. The gateway adds the key and makes
the call.
"""

import os
import re

import httpx

CONTROL_PLANE_URL = os.environ.get("CONTROL_PLANE_URL", "http://localhost:8080")
TIMEOUT_SECONDS = 100.0
CODE = re.compile(r"[a-z_]{1,60}")


class GatewayError(Exception):
    """The LLM call failed. `code` is short and stable, for translation."""

    def __init__(self, code: str):
        super().__init__(code)
        self.code = code


class LlmGateway:
    def __init__(self, client: httpx.Client | None = None):
        self._client = client or httpx.Client(base_url=CONTROL_PLANE_URL, timeout=TIMEOUT_SECONDS)

    def complete(
        self, *, session_token: str, system: str, user: str, max_output_tokens: int
    ) -> str:
        try:
            response = self._client.post(
                "/internal/llm/complete",
                headers={"Authorization": f"Bearer {session_token}"},
                json={"system": system, "user": user, "maxOutputTokens": max_output_tokens},
            )
        except httpx.HTTPError as error:
            raise GatewayError("gateway_unreachable") from error

        if response.status_code != 200:
            raise GatewayError(_code(response))
        try:
            text = response.json()["text"]
        except (ValueError, KeyError, TypeError) as error:
            raise GatewayError("gateway_error") from error
        if not isinstance(text, str):
            raise GatewayError("gateway_error")
        return text


def _code(response: httpx.Response) -> str:
    """The error code sent by the gateway, or a general one."""
    try:
        code = response.json().get("code")
    except (ValueError, AttributeError):
        code = None
    if isinstance(code, str) and CODE.fullmatch(code):
        return code
    return "gateway_error"
