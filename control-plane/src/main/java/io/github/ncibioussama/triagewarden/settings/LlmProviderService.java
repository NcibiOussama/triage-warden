package io.github.ncibioussama.triagewarden.settings;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class LlmProviderService implements LlmProviders {

	/** Below this length, showing the last characters would reveal too much. */
	private static final int MIN_KEY_LENGTH_FOR_HINT = 12;

	/** The Claude API has one address. Another one would receive the key. */
	private static final String ANTHROPIC_ADDRESS = "https://api.anthropic.com";

	private final LlmProviderRepository repository;

	private final SecretCipher cipher;

	private final BaseUrlPolicy baseUrlPolicy;

	LlmProviderService(LlmProviderRepository repository, SecretCipher cipher, BaseUrlPolicy baseUrlPolicy) {
		this.repository = repository;
		this.cipher = cipher;
		this.baseUrlPolicy = baseUrlPolicy;
	}

	@Transactional(readOnly = true)
	List<LlmProviderView> list() {
		return repository.findAllByOrderByCreatedAtAsc().stream().map(LlmProviderView::of).toList();
	}

	@Transactional
	LlmProviderView create(LlmProviderRequest request) {
		requireFreeName(request.name(), null);
		LlmProvider provider = new LlmProvider(UUID.randomUUID(), Instant.now());
		provider.setName(request.name().trim());
		provider.setKind(request.kind());
		provider.setBaseUrl(checkAddress(request));
		provider.setModel(request.model().trim());
		if (hasText(request.apiKey())) {
			storeKey(provider, request.apiKey());
		}
		// The first provider becomes the default one.
		provider.setDefault(repository.count() == 0);
		return LlmProviderView.of(repository.save(provider));
	}

	@Transactional
	LlmProviderView update(UUID id, LlmProviderRequest request) {
		LlmProvider provider = require(id);
		requireFreeName(request.name(), id);
		String baseUrl = checkAddress(request);
		boolean addressChanged = !baseUrl.equals(provider.getBaseUrl());
		// A stored key must never follow a new address: otherwise, changing the
		// address would send the key to another server.
		if (addressChanged && provider.getApiKeyCiphertext() != null && !hasText(request.apiKey())) {
			throw SettingsException.invalid("api_key_required_on_address_change");
		}
		provider.setName(request.name().trim());
		provider.setKind(request.kind());
		provider.setBaseUrl(baseUrl);
		provider.setModel(request.model().trim());
		if (hasText(request.apiKey())) {
			storeKey(provider, request.apiKey());
		}
		return LlmProviderView.of(provider);
	}

	@Transactional
	void delete(UUID id) {
		LlmProvider provider = require(id);
		repository.delete(provider);
		if (provider.isDefault()) {
			repository.findAllByOrderByCreatedAtAsc()
				.stream()
				.filter((other) -> !other.getId().equals(id))
				.findFirst()
				.ifPresent((other) -> other.setDefault(true));
		}
	}

	@Transactional
	LlmProviderView makeDefault(UUID id) {
		LlmProvider chosen = require(id);
		repository.findAll().forEach((provider) -> provider.setDefault(provider.getId().equals(id)));
		return LlmProviderView.of(chosen);
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<LlmProviderAccess> defaultProvider() {
		return repository.findAll().stream().filter(LlmProvider::isDefault).findFirst().map(this::access);
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<LlmProviderAccess> find(UUID id) {
		return repository.findById(id).map(this::access);
	}

	private LlmProviderAccess access(LlmProvider provider) {
		try {
			baseUrlPolicy.check(provider.getBaseUrl());
		}
		catch (SettingsException ex) {
			throw new AddressRefusedException(ex.code());
		}
		String apiKey = provider.getApiKeyCiphertext() == null ? null : cipher.decrypt(provider.getApiKeyCiphertext());
		return new LlmProviderAccess(provider.getId(), provider.getName(), provider.getKind(), provider.getBaseUrl(),
				provider.getModel(), apiKey);
	}

	private String checkAddress(LlmProviderRequest request) {
		String baseUrl = baseUrlPolicy.check(request.baseUrl());
		if (request.kind() == LlmProviderKind.ANTHROPIC && !baseUrl.equals(ANTHROPIC_ADDRESS)) {
			throw SettingsException.invalid("anthropic_address");
		}
		return baseUrl;
	}

	private LlmProvider require(UUID id) {
		return repository.findById(id).orElseThrow(() -> new SettingsException(HttpStatus.NOT_FOUND, "not_found"));
	}

	private void requireFreeName(String name, UUID ownId) {
		repository.findByNameIgnoreCase(name.trim()).filter((other) -> !other.getId().equals(ownId)).ifPresent((other) -> {
			throw new SettingsException(HttpStatus.CONFLICT, "name_taken");
		});
	}

	private void storeKey(LlmProvider provider, String apiKey) {
		String key = apiKey.trim();
		String last4 = key.length() >= MIN_KEY_LENGTH_FOR_HINT ? key.substring(key.length() - 4) : null;
		provider.setApiKey(cipher.encrypt(key), last4);
	}

	private static boolean hasText(String value) {
		return value != null && !value.isBlank();
	}
}
