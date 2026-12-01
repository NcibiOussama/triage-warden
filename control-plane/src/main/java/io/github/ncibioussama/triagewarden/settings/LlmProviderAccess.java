package io.github.ncibioussama.triagewarden.settings;

import java.util.UUID;

/**
 * Everything needed to call a provider, including its API key in clear text.
 * Keep it in memory only for the time of the call: never store it, never log
 * it, never send it to the console or to the agent runtime.
 *
 * @param apiKey the key, or {@code null} for a provider that needs none
 */
public record LlmProviderAccess(UUID id, String name, LlmProviderKind kind, String baseUrl, String model,
		String apiKey) {

	/** Never print the key, even by accident in a log line. */
	@Override
	public String toString() {
		return "LlmProviderAccess[id=" + id + ", name=" + name + ", kind=" + kind + ", baseUrl=" + baseUrl + ", model="
				+ model + ", apiKey=<hidden>]";
	}
}
