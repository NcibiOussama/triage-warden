package io.github.ncibioussama.triagewarden.organisation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.servlet.http.HttpSession;
import java.util.Map;

/** The rules of organisations, members and invitations. */
@Service
class OrganisationService {

	static final Duration INVITATION_LIFETIME = Duration.ofDays(7);

	static final int MAX_ORGANISATIONS_PER_USER = 10;

	static final int MAX_OPEN_INVITATIONS = 50;

	private static final int NAME_MAX = 80;

	/** A plain check: one @, something before, a dot after. Keycloak checks more. */
	private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

	private static final SecureRandom RANDOM = new SecureRandom();

	private final OrganisationRepository organisations;

	private final MembershipRepository memberships;

	private final InvitationRepository invitations;

	private final Clock clock;

	private AuditLog audit;

	/** Set after construction: the audit is optional for unit tests of the rules. */
	@Autowired
	void setAudit(AuditLog audit) {
		this.audit = audit;
	}

	private void audit(String action, String target, Map<String, ?> details) {
		if (audit != null) {
			audit.record(action, target, details);
		}
	}

	@Autowired
	OrganisationService(OrganisationRepository organisations, MembershipRepository memberships,
			InvitationRepository invitations) {
		this(organisations, memberships, invitations, Clock.systemUTC());
	}

	OrganisationService(OrganisationRepository organisations, MembershipRepository memberships,
			InvitationRepository invitations, Clock clock) {
		this.organisations = organisations;
		this.memberships = memberships;
		this.invitations = invitations;
		this.clock = clock;
	}

	// ----- views

	record OrganisationView(UUID id, String name, Role role, boolean suspended) {
	}

	record MemberView(UUID id, String name, String email, Role role, Instant joinedAt, boolean you) {
	}

	record InvitationView(UUID id, String email, Role role, Instant expiresAt) {
	}

	/** The secret is in this answer only: it is never stored nor shown again. */
	record CreatedInvitation(UUID id, String email, Role role, Instant expiresAt, String token) {
	}

	record InvitationPreview(String organisationName, String email, Role role) {
	}

	// ----- the user's organisations

	@Transactional
	List<OrganisationView> organisationsOf(OidcUser user) {
		List<Membership> mine = memberships.findAllBySubjectOrderByCreatedAtAsc(user.getSubject());
		// The member list shows the name and email of the login: keep them current.
		mine.forEach((member) -> member.setProfile(user.getEmail(), displayName(user)));
		return mine.stream()
			.map((member) -> new OrganisationView(member.getOrganisation().getId(), member.getOrganisation().getName(),
					member.getRole(), member.getOrganisation().isSuspended()))
			.toList();
	}

	@Transactional
	OrganisationView create(OidcUser user, String name, HttpSession session) {
		String cleanName = cleanName(name);
		if (memberships.countBySubject(user.getSubject()) >= MAX_ORGANISATIONS_PER_USER) {
			throw OrganisationException.conflict("too_many_organisations");
		}
		Instant now = clock.instant();
		Organisation organisation = organisations.save(new Organisation(UUID.randomUUID(), cleanName, now));
		Membership owner = new Membership(UUID.randomUUID(), organisation, user.getSubject(), Role.OWNER, now);
		owner.setProfile(user.getEmail(), displayName(user));
		memberships.save(owner);
		session.setAttribute(OrganisationAccessFilter.CHOSEN, organisation.getId());
		// The audit line refers to the organisation: write it to the database first.
		memberships.flush();
		try (OrganisationContext.Scope scope = OrganisationContext.enter(organisation.getId())) {
			audit("organisation.created", cleanName, Map.of());
		}
		return new OrganisationView(organisation.getId(), organisation.getName(), Role.OWNER, false);
	}

	void choose(OidcUser user, UUID organisationId, HttpSession session) {
		memberships.findByOrganisationIdAndSubject(organisationId, user.getSubject())
			.orElseThrow(() -> OrganisationException.notFound("not_member"));
		session.setAttribute(OrganisationAccessFilter.CHOSEN, organisationId);
	}

	@Transactional
	OrganisationView rename(CurrentMember current, String name) {
		Organisation organisation = organisations.findById(current.organisationId())
			.orElseThrow(OrganisationException::noOrganisation);
		String before = organisation.getName();
		organisation.setName(cleanName(name));
		audit("organisation.renamed", organisation.getName(), Map.of("from", before));
		return new OrganisationView(organisation.getId(), organisation.getName(), current.role(), false);
	}

	// ----- members

	List<MemberView> members(CurrentMember current) {
		return memberships.findAllByOrganisationIdOrderByCreatedAtAsc(current.organisationId())
			.stream()
			.map((member) -> view(member, current))
			.toList();
	}

	@Transactional
	MemberView changeRole(CurrentMember current, UUID memberId, Role role) {
		if (role == null) {
			throw OrganisationException.invalid("role_required");
		}
		Membership target = memberIn(current, memberId);
		if (target.getSubject().equals(current.subject())) {
			throw OrganisationException.invalid("own_role");
		}
		if ((target.getRole() == Role.OWNER || role == Role.OWNER) && current.role() != Role.OWNER) {
			throw OrganisationException.forbidden("owner_only");
		}
		Role before = target.getRole();
		target.setRole(role);
		audit("member.role_changed", target.getEmail(), Map.of("from", before.name(), "to", role.name()));
		return view(target, current);
	}

	@Transactional
	void remove(CurrentMember current, UUID memberId) {
		Membership target = memberIn(current, memberId);
		if (target.getRole() == Role.OWNER && current.role() != Role.OWNER) {
			throw OrganisationException.forbidden("owner_only");
		}
		removeKeepingAnOwner(target);
		audit("member.removed", target.getEmail(), Map.of("role", target.getRole().name()));
	}

	@Transactional
	void leave(CurrentMember current) {
		Membership me = memberIn(current, current.memberId());
		removeKeepingAnOwner(me);
		audit("member.left", me.getEmail(), Map.of("role", me.getRole().name()));
	}

	private void removeKeepingAnOwner(Membership target) {
		if (target.getRole() == Role.OWNER
				&& memberships.countByOrganisationIdAndRole(target.getOrganisation().getId(), Role.OWNER) <= 1) {
			throw OrganisationException.conflict("last_owner");
		}
		memberships.delete(target);
	}

	private Membership memberIn(CurrentMember current, UUID memberId) {
		// Looked up inside the current organisation only: an id from another
		// organisation is simply "not found".
		return memberships.findByIdAndOrganisationId(memberId, current.organisationId())
			.orElseThrow(() -> OrganisationException.notFound("member_not_found"));
	}

	// ----- invitations

	List<InvitationView> openInvitations(CurrentMember current) {
		return invitations
			.findAllByOrganisationIdAndAcceptedAtIsNullAndExpiresAtAfterOrderByCreatedAtAsc(current.organisationId(),
					clock.instant())
			.stream()
			.map((invitation) -> new InvitationView(invitation.getId(), invitation.getEmail(), invitation.getRole(),
					invitation.getExpiresAt()))
			.toList();
	}

	@Transactional
	CreatedInvitation invite(CurrentMember current, String email, Role role) {
		String cleanEmail = cleanEmail(email);
		if (role == null) {
			throw OrganisationException.invalid("role_required");
		}
		if (role == Role.OWNER && current.role() != Role.OWNER) {
			throw OrganisationException.forbidden("owner_only");
		}
		if (memberships.existsByOrganisationIdAndEmailIgnoreCase(current.organisationId(), cleanEmail)) {
			throw OrganisationException.conflict("already_member");
		}
		// A new invitation for the same email replaces the old one.
		invitations.deleteAll(invitations
			.findAllByOrganisationIdAndEmailIgnoreCaseAndAcceptedAtIsNull(current.organisationId(), cleanEmail));
		if (openInvitations(current).size() >= MAX_OPEN_INVITATIONS) {
			throw OrganisationException.conflict("too_many_invitations");
		}
		Organisation organisation = organisations.findById(current.organisationId())
			.orElseThrow(OrganisationException::noOrganisation);
		String token = newToken();
		Instant now = clock.instant();
		Invitation invitation = invitations.save(new Invitation(UUID.randomUUID(), organisation, cleanEmail, role,
				hash(token), now, now.plus(INVITATION_LIFETIME)));
		// Never the secret of the link.
		audit("invitation.created", cleanEmail, Map.of("role", role.name()));
		return new CreatedInvitation(invitation.getId(), cleanEmail, role, invitation.getExpiresAt(), token);
	}

	@Transactional
	void revoke(CurrentMember current, UUID invitationId) {
		Invitation invitation = invitations.findByIdAndOrganisationId(invitationId, current.organisationId())
			.orElseThrow(() -> OrganisationException.notFound("invitation_not_found"));
		invitations.delete(invitation);
		audit("invitation.revoked", invitation.getEmail(), Map.of("role", invitation.getRole().name()));
	}

	InvitationPreview preview(String token) {
		Invitation invitation = openInvitation(token);
		return new InvitationPreview(invitation.getOrganisation().getName(), invitation.getEmail(),
				invitation.getRole());
	}

	@Transactional
	OrganisationView accept(OidcUser user, String token, HttpSession session) {
		Invitation invitation = openInvitation(token);
		if (user.getEmail() == null || !user.getEmail().equalsIgnoreCase(invitation.getEmail())) {
			throw OrganisationException.forbidden("invitation_other_email");
		}
		Organisation organisation = invitation.getOrganisation();
		if (organisation.isSuspended()) {
			throw OrganisationException.forbidden("organisation_suspended");
		}
		if (memberships.findByOrganisationIdAndSubject(organisation.getId(), user.getSubject()).isPresent()) {
			throw OrganisationException.conflict("already_member");
		}
		if (memberships.countBySubject(user.getSubject()) >= MAX_ORGANISATIONS_PER_USER) {
			throw OrganisationException.conflict("too_many_organisations");
		}
		Instant now = clock.instant();
		Membership member = new Membership(UUID.randomUUID(), organisation, user.getSubject(), invitation.getRole(),
				now);
		member.setProfile(user.getEmail(), displayName(user));
		memberships.save(member);
		invitation.accept(now);
		session.setAttribute(OrganisationAccessFilter.CHOSEN, organisation.getId());
		try (OrganisationContext.Scope scope = OrganisationContext.enter(organisation.getId())) {
			audit("invitation.accepted", user.getEmail(), Map.of("role", invitation.getRole().name()));
		}
		return new OrganisationView(organisation.getId(), organisation.getName(), invitation.getRole(), false);
	}

	/** The same answer for unknown, used and expired: nothing to learn by guessing. */
	private Invitation openInvitation(String token) {
		if (token == null || token.isBlank() || token.length() > 100) {
			throw OrganisationException.notFound("invitation_invalid");
		}
		return invitations.findByTokenHash(hash(token.strip()))
			.filter((invitation) -> invitation.isOpen(clock.instant()))
			.orElseThrow(() -> OrganisationException.notFound("invitation_invalid"));
	}

	// ----- helpers

	private static MemberView view(Membership member, CurrentMember current) {
		return new MemberView(member.getId(), member.getDisplayName(), member.getEmail(), member.getRole(),
				member.getCreatedAt(), member.getSubject().equals(current.subject()));
	}

	private static String cleanName(String name) {
		String clean = name == null ? "" : name.strip();
		if (clean.isEmpty()) {
			throw OrganisationException.invalid("name_required");
		}
		if (clean.length() > NAME_MAX || clean.chars().anyMatch(Character::isISOControl)) {
			throw OrganisationException.invalid("name_invalid");
		}
		return clean;
	}

	private static String cleanEmail(String email) {
		String clean = email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
		if (clean.length() > 320 || !EMAIL.matcher(clean).matches()) {
			throw OrganisationException.invalid("email_invalid");
		}
		return clean;
	}

	static String displayName(OidcUser user) {
		String name = user.getFullName();
		return name != null && !name.isBlank() ? name : user.getPreferredUsername();
	}

	/** 32 random bytes: as strong as the LLM session tokens. */
	private static String newToken() {
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	static String hash(String token) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}
}
