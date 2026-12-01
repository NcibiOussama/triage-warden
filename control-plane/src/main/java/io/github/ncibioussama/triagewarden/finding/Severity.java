package io.github.ncibioussama.triagewarden.finding;

/** How serious a finding is, from the most to the least serious. */
public enum Severity {

	CRITICAL, HIGH, MEDIUM, LOW;

	/**
	 * SARIF gives a level (error, warning, note) and sometimes a numeric
	 * "security-severity" from 0 to 10, which uses the same bands as CVSS.
	 */
	static Severity of(String level, Double securitySeverity) {
		if (securitySeverity != null) {
			if (securitySeverity >= 9.0) {
				return CRITICAL;
			}
			if (securitySeverity >= 7.0) {
				return HIGH;
			}
			return securitySeverity >= 4.0 ? MEDIUM : LOW;
		}
		return switch (level == null ? "" : level) {
			case "error" -> HIGH;
			case "note", "none" -> LOW;
			default -> MEDIUM;
		};
	}
}
