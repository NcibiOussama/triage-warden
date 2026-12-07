from flask import request
from langchain_core.messages import SystemMessage


def chat(client):
    name = request.args.get("name")
    question = request.json["question"]
    client.chat.completions.create(
        model="m",
        messages=[
            # ruleid: llm01-user-input-in-system-prompt
            {"role": "system", "content": f"You help {name}."},
            # ok: llm01-user-input-in-system-prompt
            {"role": "user", "content": question},
        ],
    )
    # ruleid: llm01-user-input-in-system-prompt
    client.messages.create(model="m", max_tokens=100, system="Rules: " + question, messages=[])
    # ok: llm01-user-input-in-system-prompt
    client.messages.create(model="m", max_tokens=100, system="You are a helper.", messages=[])
    # ruleid: llm01-user-input-in-system-prompt
    return SystemMessage(content=question)
