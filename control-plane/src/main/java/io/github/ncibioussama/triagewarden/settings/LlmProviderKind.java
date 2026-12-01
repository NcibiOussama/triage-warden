package io.github.ncibioussama.triagewarden.settings;

/** The request format a provider speaks. */
public enum LlmProviderKind {

	/** Groq, OpenRouter, Gemini, Hugging Face, Ollama and many others. */
	OPENAI_COMPATIBLE,

	/** The Claude API. */
	ANTHROPIC
}
