import torch
from transformers import AutoModelForCausalLM


def load():
    # ruleid: llm03-remote-model-code
    model = AutoModelForCausalLM.from_pretrained("org/model", trust_remote_code=True)
    # ok: llm03-remote-model-code
    pinned = AutoModelForCausalLM.from_pretrained("org/model", revision="3f2a1b", trust_remote_code=True)
    # ruleid: llm03-unsafe-model-file
    state = torch.load("model.pt")
    # ok: llm03-unsafe-model-file
    weights = torch.load("model.pt", weights_only=True)
    return model, pinned, state, weights
