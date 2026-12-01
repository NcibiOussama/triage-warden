"""Chooses which code the model sees.

This is the "context engineering" step of the project. The model only knows
what we put in its prompt, and space is limited: every line costs tokens,
which cost money, time and rate limit. So we do not send the whole
repository. We send the most useful lines that fit in a budget.

For one finding, from the most to the least context:

1. "file":    the whole file, when it fits. The licence header is dropped:
              it costs tokens and says nothing about the vulnerability.
2. "method":  the method around the flagged lines, when the file is too big.
3. "window":  some lines before and after the flagged lines, when even the
              method is too big, or the language has no braces to find it.
4. "snippet": only the lines stored in the scanner report, when the source
              code was not uploaded. This is what the first version did.

Every line keeps its real line number, and the flagged lines are marked with
">>", so the model knows where to look and its reason can name a line.
"""

from dataclasses import dataclass

# About 1,500 tokens of code. Small on purpose: free plans limit tokens per
# minute, and a bigger context is not always a better one.
MAX_CONTEXT_CHARS = 6000
MAX_LINE_CHARS = 300
WINDOW_BEFORE = 40
WINDOW_AFTER = 15

NO_CODE = "(the report contains no code for this finding)"


@dataclass(frozen=True)
class Context:
    kind: str  # "file", "method", "window" or "snippet"
    text: str
    lines: int


def build_context(
    *,
    source: str | None,
    start_line: int | None,
    end_line: int | None,
    snippet: str | None,
) -> Context:
    if not source or not start_line:
        return _snippet(snippet)
    lines = source.splitlines()
    if start_line > len(lines):
        # The report and the uploaded file do not match: do not show wrong code.
        return _snippet(snippet)
    first_flagged = start_line
    last_flagged = min(max(end_line or start_line, start_line), len(lines))

    body_start = _after_header(lines)
    candidates = [
        ("file", body_start, len(lines)),
        ("method", *_enclosing_block(lines, first_flagged, last_flagged)),
    ]
    for kind, first, last in candidates:
        if first <= first_flagged and last >= last_flagged:
            text = _render(lines, first, last, first_flagged, last_flagged)
            if len(text) <= MAX_CONTEXT_CHARS:
                return Context(kind=kind, text=text, lines=last - first + 1)

    first = max(1, first_flagged - WINDOW_BEFORE)
    last = min(len(lines), last_flagged + WINDOW_AFTER)
    text = _render(lines, first, last, first_flagged, last_flagged)
    # Still too big (very long lines): drop lines from the top, the furthest
    # from the finding, until it fits.
    while len(text) > MAX_CONTEXT_CHARS and first < first_flagged:
        first += 1
        text = _render(lines, first, last, first_flagged, last_flagged)
    while len(text) > MAX_CONTEXT_CHARS and last > last_flagged:
        last -= 1
        text = _render(lines, first, last, first_flagged, last_flagged)
    return Context(kind="window", text=text[:MAX_CONTEXT_CHARS], lines=last - first + 1)


def _snippet(snippet: str | None) -> Context:
    if not snippet:
        return Context(kind="snippet", text=NO_CODE, lines=0)
    text = snippet[:MAX_CONTEXT_CHARS]
    return Context(kind="snippet", text=text, lines=len(text.splitlines()))


def _after_header(lines: list[str]) -> int:
    """The first line (from 1) after a comment block at the very top of the file."""
    index = 0
    while index < len(lines) and not lines[index].strip():
        index += 1
    if index < len(lines) and lines[index].lstrip().startswith("/*"):
        while index < len(lines) and "*/" not in lines[index]:
            index += 1
        index += 1
        while index < len(lines) and not lines[index].strip():
            index += 1
    return min(index + 1, max(len(lines), 1))


def _enclosing_block(lines: list[str], first_flagged: int, last_flagged: int) -> tuple[int, int]:
    """The lines of the method that contains the flagged lines.

    It counts braces, which is right for Java, JavaScript, C# and similar
    languages, and good enough here: braces inside strings and comments are
    rare around a method. Without braces (Python), it finds nothing useful
    and the caller falls back to a window.
    """
    depth_before = []
    depth = 0
    for line in lines:
        depth_before.append(depth)
        depth += line.count("{") - line.count("}")

    flagged_depth = depth_before[first_flagged - 1]
    if flagged_depth == 0:
        # Not inside any braces: there is no block to find.
        return 1, 0
    # Inside a class, a method body is two levels deep. The method starts on
    # the last line above that is one level less deep than its body.
    outer = 1 if flagged_depth >= 2 else 0
    start = first_flagged
    while start > 1 and depth_before[start - 1] > outer:
        start -= 1
    # Annotations just above the method belong to it (@Override, @GetMapping).
    while start > 1 and lines[start - 2].lstrip().startswith("@"):
        start -= 1
    end = last_flagged
    while end < len(lines) and depth_before[end] > outer:
        end += 1
    return start, end


def _render(lines: list[str], first: int, last: int, first_flagged: int, last_flagged: int) -> str:
    width = len(str(last))
    rendered = []
    for number in range(first, last + 1):
        mark = ">>" if first_flagged <= number <= last_flagged else "  "
        rendered.append(f"{mark} {number:>{width}} | {lines[number - 1][:MAX_LINE_CHARS]}")
    return "\n".join(rendered)
