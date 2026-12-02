package io.github.ncibioussama.triagewarden.organisation;

import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Who makes the current request, in which organisation, with which role.
 * {@link OrganisationAccessFilter} puts it on every API request of a member.
 */
public record CurrentMember(UUID memberId, UUID organisationId, String organisationName, Role role,
		String subject) {

	/** The request attribute that holds it. Absent: the user has no organisation. */
	public static final String ATTRIBUTE = CurrentMember.class.getName();

	public static CurrentMember of(HttpServletRequest request) {
		Object member = request.getAttribute(ATTRIBUTE);
		if (member instanceof CurrentMember current) {
			return current;
		}
		throw OrganisationException.noOrganisation();
	}
}
