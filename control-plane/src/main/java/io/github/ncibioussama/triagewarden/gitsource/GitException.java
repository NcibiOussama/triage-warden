package io.github.ncibioussama.triagewarden.gitsource;

import org.springframework.http.HttpStatus;

/** A refused Git action; the code is what the console translates. */
class GitException extends RuntimeException {

	private final HttpStatus status;

	GitException(HttpStatus status, String code) {
		super(code);
		this.status = status;
	}

	HttpStatus status() {
		return status;
	}

	String code() {
		return getMessage();
	}
}
