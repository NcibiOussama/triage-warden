package io.github.ncibioussama.triagewarden.settings;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.ncibioussama.triagewarden.organisation.OrganisationCipher;
import io.github.ncibioussama.triagewarden.organisation.OrganisationContext;
import io.github.ncibioussama.triagewarden.organisation.AuditLog;
import java.util.Map;

@Service
class LlmProviderService implements LlmProviders {

	/** Below this length, showing the last characters would reveal too much. */
	private static final int MIN_KEY_LENGTH_FOR_HINT = 12;

	/** The Claude API has one address. Another one would receive the key. */
	private static final String ANTHROPIC_ADDRESS = "https://api.anthropic.com";

	private final LlmProviderRepository repository;

	/** Encrypts the API keys with the organisation's key. */
	private final OrganisationCipher cipher;

	/** Reads API keys saved before, with the master key only. */
	private final SecretCipher legacyCipher;

	private final BaseUrlPolicy baseUrlPolicy;

	private final AuditLog audit;

	private final ApplicationEventPublisher events;

	LlmProviderService(LlmProviderRepository repository, OrganisationCipher cipher, SecretCipher legacyCipher,
			BaseUrlPolicy baseUrlPolicy, AuditLog audit, ApplicationEventPublisher events) {
		this.audit = audit;
		this.events = events;
		this.repository = repository;
		this.cipher = cipher;
		this.legacyCipher = legacyCipher;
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
		LlmProvider saved = repository.save(provider);
		requestQualification(saved);
		// The address and model, never the key.
		audit.record("provider.created", saved.getName(), Map.of("kind", saved.getKind().name(), "address",
				saved.getBaseUrl(), "model", saved.getModel(), "withKey", saved.getApiKeyCiphertext() != null));
		return LlmProviderView.of(saved);
	}

	@Transactional
	LlmProviderView update(UUID id, LlmProviderRequest request) {
		LlmProvider provider = require(id);
		requireFreeName(request.name(), id);
		String baseUrl = checkAddress(request);
		boolean addressChanged = !baseUrl.equals(provider.getBaseUrl());
		boolean modelChanged = !request.model().trim().equals(provider.getModel());
		// A stored key must never follow a new address: otherwise, changing the
		// address would send the key to another server.
		if (addressChanged && provider.getApiKeyCiphertext() != null && !hasText(request.apiKey())) {
			throw SettingsException.invalid("api_key_required_on_address_change");
		}
		provider.setName(request.name().trim());
		provider.setKind(request.kind());
		provider.setBaseUrl(baseUrl);
		provider.setModel(request.model().trim());
		boolean keyChanged = hasText(request.apiKey());
		if (keyChanged) {
			storeKey(provider, request.apiKey());
		}
		// What was measured no longer applies to another key, model or address.
		if (keyChanged || addressChanged || modelChanged) {
			provider.forgetQualification();
			requestQualification(provider);
		}
		audit.record("provider.updated", provider.getName(), Map.of("address", provider.getBaseUrl(), "model",
				provider.getModel(), "addressChanged", addressChanged, "keyChanged", keyChanged));
		return LlmProviderView.of(provider);
	}

	@Transactional
	void delete(UUID id) {
		LlmProvider provider = require(id);
		repository.delete(provider);
		audit.record("provider.deleted", provider.getName(), Map.of());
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
		if ("BLOCKED".equals(chosen.getLevel())) {
			throw new SettingsException(HttpStatus.CONFLICT, "model_blocked");
		}
		repository.findAll().forEach((provider) -> provider.setDefault(provider.getId().equals(id)));
		audit.record("provider.default", chosen.getName(), Map.of());
		return LlmProviderView.of(chosen);
	}

	/**
	 * An admin accepts the risk of a provider below the bar, or not measured
	 * yet. Never for a blocked one: a model steered by text in the code must
	 * not judge security findings.
	 */
	@Transactional
	LlmProviderView acceptWarning(UUID id) {
		LlmProvider provider = require(id);
		if ("BLOCKED".equals(provider.getLevel())) {
			throw new SettingsException(HttpStatus.CONFLICT, "model_blocked");
		}
		String by = "unknown";
		if (SecurityContextHolder.getContext().getAuthentication() != null
				&& SecurityContextHolder.getContext().getAuthentication().getPrincipal() instanceof OidcUser user) {
			by = user.getEmail() != null ? user.getEmail() : user.getPreferredUsername();
		}
		provider.acceptWarning(by, Instant.now());
		audit.record("provider.warning_accepted", provider.getName(),
				Map.of("model", provider.getModel(), "level", provider.getLevel()));
		return LlmProviderView.of(provider);
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<Standing> standing(UUID providerId) {
		return repository.findById(providerId)
			.map((provider) -> new Standing(provider.getLevel(), provider.getWarningAcceptedAt() != null));
	}

	/** Measures a provider again (Settings, "Run again"). */
	@Transactional
	LlmProviderView qualifyAgain(UUID id) {
		LlmProvider provider = require(id);
		requestQualification(provider);
		return LlmProviderView.of(provider);
	}

	/** Runs after the commit, so the qualification sees the saved provider. */
	private void requestQualification(LlmProvider provider) {
		events.publishEvent(new QualificationWanted(
				OrganisationContext.current().orElseThrow(), provider.getId()));
	}

	@Override
	@Transactional
	public void qualificationStarted(UUID providerId) {
		repository.findById(providerId).ifPresent(LlmProvider::qualifying);
	}

	@Override
	@Transactional
	public void qualificationDone(UUID providerId, String level, String numbers) {
		repository.findById(providerId).ifPresent((provider) -> {
			provider.qualified(level, numbers, Instant.now());
			audit.recordSystem("platform", "provider.qualified", provider.getName(),
					Map.of("model", provider.getModel(), "level", level));
		});
	}

	@Override
	@Transactional
	public void qualificationFailed(UUID providerId, String code) {
		repository.findById(providerId).ifPresent((provider) -> provider.qualificationFailed(code));
	}

	@Override
	@Transactional(readOnly = true)
	public List<Choice> choices() {
		return repository.findAllByOrderByCreatedAtAsc()
			.stream()
			.map((provider) -> new Choice(provider.getId(), provider.getName(), provider.getModel()))
			.toList();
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
		String apiKey = decryptKey(provider.getApiKeyCiphertext());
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

	private String decryptKey(String stored) {
		if (stored == null) {
			return null;
		}
		return OrganisationCipher.isEncrypted(stored) ? cipher.decrypt(stored) : legacyCipher.decrypt(stored);
	}

	private static boolean hasText(String value) {
		return value != null && !value.isBlank();
	}
}
