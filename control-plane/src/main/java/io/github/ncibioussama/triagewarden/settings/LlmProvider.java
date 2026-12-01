package io.github.ncibioussama.triagewarden.settings;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "llm_provider")
class LlmProvider {

	@Id
	private UUID id;

	private String name;

	@Enumerated(EnumType.STRING)
	private LlmProviderKind kind;

	@Column(name = "base_url")
	private String baseUrl;

	private String model;

	@Column(name = "api_key_ciphertext")
	private String apiKeyCiphertext;

	@Column(name = "api_key_last4")
	private String apiKeyLast4;

	@Column(name = "is_default")
	private boolean isDefault;

	@Column(name = "created_at")
	private Instant createdAt;

	protected LlmProvider() {
	}

	LlmProvider(UUID id, Instant createdAt) {
		this.id = id;
		this.createdAt = createdAt;
	}

	UUID getId() {
		return id;
	}

	String getName() {
		return name;
	}

	void setName(String name) {
		this.name = name;
	}

	LlmProviderKind getKind() {
		return kind;
	}

	void setKind(LlmProviderKind kind) {
		this.kind = kind;
	}

	String getBaseUrl() {
		return baseUrl;
	}

	void setBaseUrl(String baseUrl) {
		this.baseUrl = baseUrl;
	}

	String getModel() {
		return model;
	}

	void setModel(String model) {
		this.model = model;
	}

	String getApiKeyCiphertext() {
		return apiKeyCiphertext;
	}

	String getApiKeyLast4() {
		return apiKeyLast4;
	}

	void setApiKey(String ciphertext, String last4) {
		this.apiKeyCiphertext = ciphertext;
		this.apiKeyLast4 = last4;
	}

	boolean isDefault() {
		return isDefault;
	}

	void setDefault(boolean isDefault) {
		this.isDefault = isDefault;
	}

	Instant getCreatedAt() {
		return createdAt;
	}
}
