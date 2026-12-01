package io.github.ncibioussama.triagewarden.settings;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface LlmProviderRepository extends JpaRepository<LlmProvider, UUID> {

	List<LlmProvider> findAllByOrderByCreatedAtAsc();

	Optional<LlmProvider> findByNameIgnoreCase(String name);
}
