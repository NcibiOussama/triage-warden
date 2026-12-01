package io.github.ncibioussama.triagewarden.settings;

import org.springframework.http.HttpStatus;

/**
 * A refused settings change. The code is stable and short, so the console can
 * translate it into the user's language.
 */
class SettingsException extends RuntimeException {

	private final HttpStatus status;

	private final String code;

	SettingsException(HttpStatus status, String code) {
		super(code);
		this.status = status;
		this.code = code;
	}

	static SettingsException invalid(String code) {
		return new SettingsException(HttpStatus.BAD_REQUEST, code);
	}

	HttpStatus status() {
		return status;
	}

	String code() {
		return code;
	}
}
