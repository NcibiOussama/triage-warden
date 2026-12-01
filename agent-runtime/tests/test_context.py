from app.context import MAX_CONTEXT_CHARS, NO_CODE, build_context

JAVA = """\
/**
 * Licence header. It costs tokens and says nothing about the bug.
 */
package com.example;

import java.sql.Connection;

public class UserRepository {

    private final Connection connection;

    @Override
    public User find(String name) throws Exception {
        String query = "select * from users where name = '" + name + "'";
        return run(connection
            .createStatement()
            .executeQuery(query));
    }

    public int count() {
        return 0;
    }
}
"""


def lines_of(context) -> list[str]:
    return context.text.split("\n")


def test_without_source_it_shows_only_the_snippet_of_the_report():
    context = build_context(source=None, start_line=14, end_line=14, snippet="String q = a + b;")

    assert context.kind == "snippet"
    assert context.text == "String q = a + b;"
    assert context.lines == 1


def test_without_source_and_without_snippet_it_says_so():
    context = build_context(source=None, start_line=None, end_line=None, snippet=None)

    assert (context.kind, context.text, context.lines) == ("snippet", NO_CODE, 0)


def test_a_small_file_is_shown_whole_without_its_licence_header():
    context = build_context(source=JAVA, start_line=14, end_line=14, snippet="ignored")

    assert context.kind == "file"
    assert "Licence header" not in context.text
    assert lines_of(context)[0] == "    4 | package com.example;"
    assert lines_of(context)[-1] == "   23 | }"
    assert context.lines == 20


def test_every_line_keeps_its_real_number_and_the_flagged_lines_are_marked():
    context = build_context(source=JAVA, start_line=15, end_line=17, snippet=None)

    marked = [line for line in lines_of(context) if line.startswith(">>")]
    assert [line.split("|")[0].strip() for line in marked] == [">> 15", ">> 16", ">> 17"]
    assert ">> 15 |         return run(connection" in context.text
    assert "   14 |         String query" in context.text


def test_a_big_file_is_cut_down_to_the_method_around_the_finding():
    filler = "\n".join(f"    public int filler{i}() {{ return {i}; }}" for i in range(400))
    source = JAVA.replace("    public int count() {", filler + "\n\n    public int count() {")

    context = build_context(source=source, start_line=14, end_line=14, snippet=None)

    assert context.kind == "method"
    assert lines_of(context)[0] == "   12 |     @Override"
    assert lines_of(context)[1].endswith("public User find(String name) throws Exception {")
    assert lines_of(context)[-1] == "   18 |     }"
    assert "filler" not in context.text
    assert context.lines == 7


def test_a_method_too_big_for_the_budget_becomes_a_window_that_fits():
    body = "\n".join(
        f'        log("step {i} of a very long method that goes on and on");' for i in range(300)
    )
    source = (
        "class Big {\n    void run(String input) {\n"
        + body
        + "\n        exec(input);\n"
        + body
        + "\n    }\n}\n"
    )
    flagged = 2 + 300 + 1

    context = build_context(source=source, start_line=flagged, end_line=flagged, snippet=None)

    assert context.kind == "window"
    assert len(context.text) <= MAX_CONTEXT_CHARS
    assert f">> {flagged} |         exec(input);" in context.text
    # More lines before the finding than after: values are defined above.
    numbers = [int(line[2:].split("|")[0]) for line in lines_of(context)]
    assert flagged - numbers[0] > numbers[-1] - flagged


def test_a_language_without_braces_gets_a_window():
    python = "\n".join(
        ["import os", "", "def run(name):"] + [f"    step_{i}()" for i in range(500)]
    )

    context = build_context(source=python, start_line=200, end_line=200, snippet=None)

    assert context.kind == "window"
    assert ">> 200 |     step_196()" in context.text
    assert len(context.text) <= MAX_CONTEXT_CHARS


def test_very_long_lines_are_cut_and_the_budget_still_holds():
    source = "class A {\n  void run() {\n" + "\n".join("x" * 5000 for _ in range(60)) + "\n  }\n}\n"

    context = build_context(source=source, start_line=30, end_line=30, snippet=None)

    assert len(context.text) <= MAX_CONTEXT_CHARS
    assert all(len(line) <= 320 for line in lines_of(context))
    assert any(line.startswith(">> 30 |") for line in lines_of(context))


def test_a_report_that_does_not_match_the_file_falls_back_to_the_snippet():
    context = build_context(
        source="class A {}\n", start_line=99, end_line=99, snippet="from report"
    )

    assert (context.kind, context.text) == ("snippet", "from report")


def test_an_end_line_before_the_start_or_past_the_file_is_tolerated():
    before = build_context(source=JAVA, start_line=14, end_line=3, snippet=None)
    past = build_context(source=JAVA, start_line=22, end_line=999, snippet=None)

    assert [line for line in lines_of(before) if line.startswith(">>")][0].startswith(">> 14")
    assert len([line for line in lines_of(past) if line.startswith(">>")]) == 2
