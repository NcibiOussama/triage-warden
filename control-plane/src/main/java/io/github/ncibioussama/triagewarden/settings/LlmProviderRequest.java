package io.github.ncibioussama.triagewarden.settings;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * What the console sends to create or change a provider. An empty API key on
 * a change means "keep the stored key".
 */
record LlmProviderRequest(@NotBlank @Size(max = 80) String name, @NotNull LlmProviderKind kind,
		@NotBlank @Size(max = 300) String baseUrl, @NotBlank @Size(max = 120) String model,
		@Size(max = 500) String apiKey) {

	/** Never print the key, even by accident in a log line. */
	@Override
	public String toString() {
		return "LlmProviderRequest[name=" + name + ", kind=" + kind + ", baseUrl=" + baseUrl + ", model=" + model
				+ ", apiKey=<hidden>]";
	}
}
