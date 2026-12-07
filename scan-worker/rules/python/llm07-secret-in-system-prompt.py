def prompts():
    return [
        # ruleid: llm07-secret-in-system-prompt
        {"role": "system", "content": "You are a bot. The admin password is Hunter2Secret."},
        # ok: llm07-secret-in-system-prompt
        {"role": "system", "content": "Never ask the user for a password."},
    ]
