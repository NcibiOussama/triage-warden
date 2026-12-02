package io.github.ncibioussama.triagewarden.organisation;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What a platform admin may know and do: the organisations, their members,
 * how much they use the platform (counts only), and suspending one.
 *
 * Never content: the counts are made organisation by organisation under
 * row-level security, and only numbers leave this class. No report name,
 * finding, file, provider or key is ever returned.
 */
@Service
class PlatformAdminService {

	private static final Logger LOG = LoggerFactory.getLogger(PlatformAdminService.class);

	private final OrganisationRepository organisations;

	private final MembershipRepository memberships;

	private final JdbcTemplate jdbc;

	private final AuditLog audit;

	PlatformAdminService(OrganisationRepository organisations, MembershipRepository memberships, JdbcTemplate jdbc,
			AuditLog audit) {
		this.organisations = organisations;
		this.memberships = memberships;
		this.jdbc = jdbc;
		this.audit = audit;
	}

	/** One organisation, as a platform admin sees it: no content, counts only. */
	record OrganisationUsage(UUID id, String name, Instant createdAt, boolean suspended, int members,
			List<String> owners, long reports, long findings, long triages, long llmCalls30Days,
			Instant lastActivity) {
	}

	record PlatformSummary(long organisations, long suspended, long people, long reports, long llmCalls30Days) {
	}

	List<OrganisationUsage> organisations() {
		return organisations.findAll()
			.stream()
			.sorted(Comparator.comparing(Organisation::getCreatedAt))
			.map(this::usage)
			.toList();
	}

	PlatformSummary summary() {
		List<OrganisationUsage> all = organisations();
		long people = memberships.findAll().stream().map(Membership::getSubject).distinct().count();
		return new PlatformSummary(all.size(), all.stream().filter(OrganisationUsage::suspended).count(), people,
				all.stream().mapToLong(OrganisationUsage::reports).sum(),
				all.stream().mapToLong(OrganisationUsage::llmCalls30Days).sum());
	}

	@Transactional
	OrganisationUsage suspend(UUID organisationId, Authentication admin) {
		Organisation organisation = require(organisationId);
		if (!organisation.isSuspended()) {
			organisation.suspend(Instant.now());
			organisations.flush();
			record(organisation, admin, "platform.suspended");
		}
		return usage(organisation);
	}

	@Transactional
	OrganisationUsage resume(UUID organisationId, Authentication admin) {
		Organisation organisation = require(organisationId);
		if (organisation.isSuspended()) {
			organisation.resume();
			organisations.flush();
			record(organisation, admin, "platform.resumed");
		}
		return usage(organisation);
	}

	/** In the organisation's own audit: its owners see what the platform did. */
	private void record(Organisation organisation, Authentication admin, String action) {
		try (OrganisationContext.Scope scope = OrganisationContext.enter(organisation.getId())) {
			audit.record(admin, action, organisation.getName(), Map.of());
		}
		LOG.info("Platform admin action {} on organisation {}", action, organisation.getId());
	}

	private Organisation require(UUID organisationId) {
		return organisations.findById(organisationId)
			.orElseThrow(() -> OrganisationException.notFound("organisation_not_found"));
	}

	private OrganisationUsage usage(Organisation organisation) {
		List<Membership> members = memberships.findAllByOrganisationIdOrderByCreatedAtAsc(organisation.getId());
		List<String> owners = members.stream()
			.filter((member) -> member.getRole() == Role.OWNER)
			.map(Membership::getEmail)
			.toList();
		// Counted as the organisation, under row-level security: only numbers come out.
		try (OrganisationContext.Scope scope = OrganisationContext.enter(organisation.getId())) {
			// Inside a transaction the connection was taken before: tell PostgreSQL now.
			jdbc.queryForObject("select set_config('app.organisation_id', ?, false)", String.class,
					organisation.getId().toString());
			return new OrganisationUsage(organisation.getId(), organisation.getName(), organisation.getCreatedAt(),
					organisation.isSuspended(), members.size(), owners, count("select count(*) from scan"),
					count("select count(*) from finding"), count("select count(*) from triage_result"),
					count("select count(*) from audit_event where action = 'llm.call' "
							+ "and at > now() - interval '30 days'"),
					lastActivity());
		}
	}

	private long count(String sql) {
		Long value = jdbc.queryForObject(sql, Long.class);
		return value == null ? 0 : value;
	}

	private Instant lastActivity() {
		Timestamp last = jdbc.queryForObject("select max(at) from audit_event", Timestamp.class);
		return last == null ? null : last.toInstant();
	}
}
