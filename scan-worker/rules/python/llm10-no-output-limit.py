def ask(client, params):
    # ruleid: llm10-no-output-limit
    client.chat.completions.create(model="m", messages=[])
    # ok: llm10-no-output-limit
    client.chat.completions.create(model="m", messages=[], max_tokens=500)
    # ok: llm10-no-output-limit
    client.chat.completions.create(**params)
    # ruleid: llm10-no-output-limit
    client.responses.create(model="m", input="hi")
    # ok: llm10-no-output-limit
    client.responses.create(model="m", input="hi", max_output_tokens=200)
