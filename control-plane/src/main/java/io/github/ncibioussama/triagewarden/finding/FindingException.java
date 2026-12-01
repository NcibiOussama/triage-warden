package io.github.ncibioussama.triagewarden.finding;

import org.springframework.http.HttpStatus;

/** A refused request, with a short stable code that the console translates. */
class FindingException extends RuntimeException {

	private final HttpStatus status;

	private final String code;

	FindingException(HttpStatus status, String code) {
		super(code);
		this.status = status;
		this.code = code;
	}

	static FindingException invalid(String code) {
		return new FindingException(HttpStatus.BAD_REQUEST, code);
	}

	HttpStatus status() {
		return status;
	}

	String code() {
		return code;
	}
}
