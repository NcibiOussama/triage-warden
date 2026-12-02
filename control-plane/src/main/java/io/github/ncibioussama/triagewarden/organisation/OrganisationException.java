package io.github.ncibioussama.triagewarden.organisation;

import org.springframework.http.HttpStatus;

/**
 * A refused organisation action. The code is short and stable, so the
 * console can translate it.
 */
class OrganisationException extends RuntimeException {

	private final HttpStatus status;

	private final String code;

	OrganisationException(HttpStatus status, String code) {
		super(code);
		this.status = status;
		this.code = code;
	}

	static OrganisationException invalid(String code) {
		return new OrganisationException(HttpStatus.BAD_REQUEST, code);
	}

	static OrganisationException forbidden(String code) {
		return new OrganisationException(HttpStatus.FORBIDDEN, code);
	}

	static OrganisationException conflict(String code) {
		return new OrganisationException(HttpStatus.CONFLICT, code);
	}

	static OrganisationException notFound(String code) {
		return new OrganisationException(HttpStatus.NOT_FOUND, code);
	}

	static OrganisationException noOrganisation() {
		return forbidden("no_organisation");
	}

	HttpStatus status() {
		return status;
	}

	String code() {
		return code;
	}
}
