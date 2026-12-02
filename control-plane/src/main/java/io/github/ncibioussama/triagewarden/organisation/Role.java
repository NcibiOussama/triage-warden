package io.github.ncibioussama.triagewarden.organisation;

/**
 * The role of a member in an organisation. Each role has the rights of the
 * roles after it: an owner can do everything an admin can, and so on.
 *
 * - VIEWER: reads reports, findings, verdicts and members.
 * - REVIEWER: also imports reports, runs triage and deletes reports.
 * - ADMIN: also manages the LLM providers, invitations and members.
 * - OWNER: also makes or removes owners. An organisation keeps one at least.
 */
public enum Role {

	OWNER, ADMIN, REVIEWER, VIEWER;

	/** True when this role has at least the rights of the other one. */
	public boolean atLeast(Role other) {
		return ordinal() <= other.ordinal();
	}

	/** The name Spring Security uses in its rules, like ROLE_ADMIN. */
	public String authority() {
		return "ROLE_" + name();
	}
}
