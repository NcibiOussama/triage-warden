package io.github.ncibioussama.triagewarden.organisation;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface MembershipRepository extends JpaRepository<Membership, UUID> {

	Optional<Membership> findByOrganisationIdAndSubject(UUID organisationId, String subject);

	Optional<Membership> findFirstBySubjectOrderByCreatedAtAsc(String subject);

	List<Membership> findAllBySubjectOrderByCreatedAtAsc(String subject);

	List<Membership> findAllByOrganisationIdOrderByCreatedAtAsc(UUID organisationId);

	Optional<Membership> findByIdAndOrganisationId(UUID id, UUID organisationId);

	long countBySubject(String subject);

	long countByOrganisationIdAndRole(UUID organisationId, Role role);

	boolean existsByOrganisationIdAndEmailIgnoreCase(UUID organisationId, String email);
}
