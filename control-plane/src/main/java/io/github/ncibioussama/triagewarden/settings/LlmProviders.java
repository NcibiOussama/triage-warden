package io.github.ncibioussama.triagewarden.settings;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * How the rest of the control plane gets a provider to call. This is the only
 * place where an API key leaves the settings module, decrypted.
 *
 * Both methods check the address of the provider again. A host name can
 * resolve to a different address than on the day it was saved (DNS
 * rebinding), so the check that ran in Settings is not enough.
 */
public interface LlmProviders {

	/** The provider used for triage, or empty when none is configured. */
	Optional<LlmProviderAccess> defaultProvider();

	Optional<LlmProviderAccess> find(UUID id);

	/** The providers of the current organisation, without any key, oldest first. */
	List<Choice> choices();

	/** A provider to choose from: no key, no address. */
	record Choice(UUID id, String name, String model) {
	}

	/**
	 * Published after a provider of an organisation was added, or its key,
	 * model or address changed, or an admin asked to measure it again: the
	 * qualification listens to it.
	 */
	record QualificationWanted(UUID organisationId, UUID providerId) {
	}

	/**
	 * What a provider may do: its level (RECOMMENDED, ALLOWED, BLOCKED,
	 * UNMEASURED) and whether an admin accepted the risk of using it below
	 * the bar.
	 */
	record Standing(String level, boolean warningAccepted) {
	}

	Optional<Standing> standing(UUID providerId);

	/** The qualification of a provider of the current organisation started. */
	void qualificationStarted(UUID providerId);

	/** Its result: the level and the numbers behind it (JSON). */
	void qualificationDone(UUID providerId, String level, String numbers);

	/** It could not run (for example: no benchmark set, or the token limit). */
	void qualificationFailed(UUID providerId, String code);

	/** The address of a provider no longer passes the safety rules. */
	class AddressRefusedException extends RuntimeException {

		public AddressRefusedException(String code) {
			super(code);
		}
	}
}
