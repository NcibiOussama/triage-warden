package io.github.ncibioussama.triagewarden.organisation;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface InvitationRepository extends JpaRepository<Invitation, UUID> {

	Optional<Invitation> findByTokenHash(String tokenHash);

	Optional<Invitation> findByIdAndOrganisationId(UUID id, UUID organisationId);

	List<Invitation> findAllByOrganisationIdAndAcceptedAtIsNullAndExpiresAtAfterOrderByCreatedAtAsc(
			UUID organisationId, Instant now);

	List<Invitation> findAllByOrganisationIdAndEmailIgnoreCaseAndAcceptedAtIsNull(UUID organisationId, String email);
}
