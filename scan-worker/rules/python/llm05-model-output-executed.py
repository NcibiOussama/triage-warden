import os

from flask import render_template_string


def run(client, cursor, llm):
    answer = client.chat.completions.create(model="m", messages=[], max_tokens=50)
    code = answer.choices[0].message.content
    # ruleid: llm05-model-output-executed
    eval(code)
    # ruleid: llm05-model-output-executed
    os.system("ls " + code)
    # ruleid: llm05-model-output-executed
    cursor.execute("SELECT * FROM t WHERE name = '" + code + "'")
    # ok: llm05-model-output-executed
    cursor.execute("SELECT * FROM t WHERE name = %s", (code,))
    html = llm.invoke("Write a greeting").content
    # ruleid: llm05-model-output-executed
    return render_template_string(html)


def safe():
    # ok: llm05-model-output-executed
    eval("1 + 1")
