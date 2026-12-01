/**
 * The only door to the LLM providers.
 *
 * The agent runtime builds the prompts, but it has no API key and no access
 * to the internet. It asks this gateway to make each call. The gateway adds
 * the key, talks to the provider, and gives back the text. A call is accepted
 * only with the token of an open session, which is short-lived, tied to one
 * provider, and limited to a few calls.
 */
@org.springframework.modulith.ApplicationModule(displayName = "LLM gateway")
package io.github.ncibioussama.triagewarden.llmgateway;
