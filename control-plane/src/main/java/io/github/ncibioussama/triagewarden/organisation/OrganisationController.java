package io.github.ncibioussama.triagewarden.organisation;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.github.ncibioussama.triagewarden.organisation.OrganisationService.CreatedInvitation;
import io.github.ncibioussama.triagewarden.organisation.OrganisationService.InvitationPreview;
import io.github.ncibioussama.triagewarden.organisation.OrganisationService.InvitationView;
import io.github.ncibioussama.triagewarden.organisation.OrganisationService.MemberView;
import io.github.ncibioussama.triagewarden.organisation.OrganisationService.OrganisationView;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Organisations, members and invitations. Who may call what is in the
 * security rules (identity.SecurityConfig); the finer rules, like "only an
 * owner makes owners", are in {@link OrganisationService}.
 *
 * Invitation secrets travel in the request body, never in an address, so
 * they do not end up in server logs.
 */
@RestController
class OrganisationController {

	record NameRequest(String name) {
	}

	record ChooseRequest(UUID organisationId) {
	}

	record RoleRequest(Role role) {
	}

	record InviteRequest(String email, Role role) {
	}

	record TokenRequest(String token) {
	}

	private final OrganisationService service;

	private final AuditLog audit;

	OrganisationController(OrganisationService service, AuditLog audit) {
		this.service = service;
		this.audit = audit;
	}

	// ----- any logged-in user, with or without an organisation

	@PostMapping("/api/organisations")
	@ResponseStatus(HttpStatus.CREATED)
	OrganisationView create(@AuthenticationPrincipal OidcUser user, @RequestBody NameRequest body,
			HttpServletRequest request) {
		return service.create(user, body.name(), request.getSession());
	}

	@PutMapping("/api/me/organisation")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void choose(@AuthenticationPrincipal OidcUser user, @RequestBody ChooseRequest body, HttpServletRequest request) {
		if (body.organisationId() == null) {
			throw OrganisationException.notFound("not_member");
		}
		service.choose(user, body.organisationId(), request.getSession());
	}

	@PostMapping("/api/invitations/preview")
	InvitationPreview preview(@RequestBody TokenRequest body) {
		return service.preview(body.token());
	}

	@PostMapping("/api/invitations/accept")
	OrganisationView accept(@AuthenticationPrincipal OidcUser user, @RequestBody TokenRequest body,
			HttpServletRequest request) {
		return service.accept(user, body.token(), request.getSession());
	}

	// ----- members of the current organisation

	@GetMapping("/api/organisation/members")
	List<MemberView> members(HttpServletRequest request) {
		return service.members(CurrentMember.of(request));
	}

	@PostMapping("/api/organisation/leave")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void leave(HttpServletRequest request) {
		service.leave(CurrentMember.of(request));
	}

	// ----- admins

	@PutMapping("/api/organisation")
	OrganisationView rename(@RequestBody NameRequest body, HttpServletRequest request) {
		return service.rename(CurrentMember.of(request), body.name());
	}

	@PutMapping("/api/organisation/members/{id}")
	MemberView changeRole(@PathVariable UUID id, @RequestBody RoleRequest body, HttpServletRequest request) {
		return service.changeRole(CurrentMember.of(request), id, body.role());
	}

	@DeleteMapping("/api/organisation/members/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void remove(@PathVariable UUID id, HttpServletRequest request) {
		service.remove(CurrentMember.of(request), id);
	}

	@GetMapping("/api/organisation/invitations")
	List<InvitationView> invitations(HttpServletRequest request) {
		return service.openInvitations(CurrentMember.of(request));
	}

	@PostMapping("/api/organisation/invitations")
	@ResponseStatus(HttpStatus.CREATED)
	CreatedInvitation invite(@RequestBody InviteRequest body, HttpServletRequest request) {
		return service.invite(CurrentMember.of(request), body.email(), body.role());
	}

	@DeleteMapping("/api/organisation/invitations/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void revoke(@PathVariable UUID id, HttpServletRequest request) {
		service.revoke(CurrentMember.of(request), id);
	}

	// ----- owners

	/** The audit trail, newest first, 50 lines at a time; "before" pages back. */
	@GetMapping("/api/organisation/audit")
	List<AuditLog.Entry> audit(@RequestParam(required = false) Long before) {
		return audit.read(before, 50);
	}

	@ExceptionHandler(OrganisationException.class)
	ResponseEntity<Map<String, String>> refused(OrganisationException ex) {
		return ResponseEntity.status(ex.status()).body(Map.of("code", ex.code()));
	}
}
