package io.github.ncibioussama.triagewarden.settings;

import java.time.Instant;
import java.util.UUID;

/**
 * What the console receives. It has no field for the key or its ciphertext:
 * a key can be written, never read back.
 */
record LlmProviderView(UUID id, String name, LlmProviderKind kind, String baseUrl, String model, boolean hasApiKey,
		String apiKeyLast4, boolean isDefault, String level, String qualificationStatus, String qualification,
		String qualificationError, Instant qualifiedAt, String warningAcceptedBy, Instant warningAcceptedAt) {

	static LlmProviderView of(LlmProvider provider) {
		return new LlmProviderView(provider.getId(), provider.getName(), provider.getKind(), provider.getBaseUrl(),
				provider.getModel(), provider.getApiKeyCiphertext() != null, provider.getApiKeyLast4(),
				provider.isDefault(), provider.getLevel(), provider.getQualificationStatus(),
				provider.getQualification(), provider.getQualificationError(), provider.getQualifiedAt(),
				provider.getWarningAcceptedBy(), provider.getWarningAcceptedAt());
	}
}
