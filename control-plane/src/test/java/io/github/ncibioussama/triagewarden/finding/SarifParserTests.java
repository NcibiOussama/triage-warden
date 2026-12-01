package io.github.ncibioussama.triagewarden.finding;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.ncibioussama.triagewarden.finding.SarifParser.ParsedFinding;
import io.github.ncibioussama.triagewarden.finding.SarifParser.ParsedScan;
import tools.jackson.databind.json.JsonMapper;

class SarifParserTests {

	private final SarifParser parser = new SarifParser(JsonMapper.builder().build());

	@Test
	void readsTheToolAndEveryFinding() {
		ParsedScan scan = parser.parse(sample());

		assertThat(scan.tool()).isEqualTo("Semgrep OSS");
		assertThat(scan.findings()).hasSize(5);
	}

	@Test
	void readsTheLocationAndTheCodeOfAFinding() {
		ParsedFinding sqli = find("java.lang.security.audit.sqli.jdbc-sqli.jdbc-sqli");

		assertThat(sqli.message()).startsWith("Detected a formatted string in a SQL statement");
		assertThat(sqli.filePath()).isEqualTo("src/main/java/com/example/UserRepository.java");
		assertThat(sqli.startLine()).isEqualTo(88);
		assertThat(sqli.endLine()).isEqualTo(90);
		assertThat(sqli.snippet()).contains("select * from users");
	}

	@Test
	void takesTheSeverityFromTheScoreThenFromTheLevel() {
		// A score of 9.1, written as text, wins over the "warning" level.
		assertThat(find("java.lang.security.audit.sqli.jdbc-sqli.jdbc-sqli").severity()).isEqualTo(Severity.CRITICAL);
		// A score of 5.3, written as a number.
		assertThat(find("java.lang.security.audit.crypto.use-of-md5.use-of-md5").severity()).isEqualTo(Severity.MEDIUM);
		// No score: the level of the rule ("error").
		assertThat(find("java.lang.security.audit.path-traversal.path-traversal").severity()).isEqualTo(Severity.HIGH);
		// No score: the level of the result ("note").
		assertThat(find("java.lang.security.audit.verbose-error.verbose-error").severity()).isEqualTo(Severity.LOW);
	}

	@Test
	void acceptsAFindingWithNoLocationAndNoRuleMetadata() {
		ParsedFinding bare = find("custom.rule.without.metadata");

		assertThat(bare.severity()).isEqualTo(Severity.MEDIUM);
		assertThat(bare.filePath()).isNull();
		assertThat(bare.startLine()).isNull();
		assertThat(bare.snippet()).isNull();
	}

	@Test
	void keepsHtmlInAMessageAsPlainText() {
		// The parser does not try to clean HTML: the console shows it as text.
		assertThat(find("java.lang.security.audit.path-traversal.path-traversal").message())
			.endsWith("<script>alert(1)</script>");
	}

	@ParameterizedTest
	@CsvSource({ "9.0, CRITICAL", "8.9, HIGH", "7.0, HIGH", "6.9, MEDIUM", "4.0, MEDIUM", "3.9, LOW", "0, LOW" })
	void mapsAScoreToASeverity(double score, Severity expected) {
		assertThat(Severity.of("warning", score)).isEqualTo(expected);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "not json", "[]", "{}", "{\"runs\": \"no\"}", "{\"version\": \"2.1.0\"}" })
	void refusesAFileThatIsNotSarif(String content) {
		assertThatThrownBy(() -> parser.parse(stream(content))).isInstanceOf(FindingException.class)
			.hasMessage("not_sarif");
	}

	@Test
	void acceptsAReportWithNoFinding() {
		ParsedScan scan = parser
			.parse(stream("{\"runs\":[{\"tool\":{\"driver\":{\"name\":\"Semgrep OSS\"}},\"results\":[]}]}"));

		assertThat(scan.findings()).isEmpty();
	}

	@Test
	void cutsATextThatIsTooLong() {
		String message = "x".repeat(5000);

		ParsedScan scan = parser.parse(stream(report(1, message)));

		assertThat(scan.findings().get(0).message()).hasSize(2000);
	}

	@Test
	void refusesAReportWithTooManyFindings() {
		assertThat(parser.parse(stream(report(SarifParser.MAX_FINDINGS, "m"))).findings())
			.hasSize(SarifParser.MAX_FINDINGS);

		assertThatThrownBy(() -> parser.parse(stream(report(SarifParser.MAX_FINDINGS + 1, "m"))))
			.isInstanceOf(FindingException.class)
			.hasMessage("too_many_findings");
	}

	private ParsedFinding find(String ruleId) {
		return parser.parse(sample())
			.findings()
			.stream()
			.filter((finding) -> finding.ruleId().equals(ruleId))
			.findFirst()
			.orElseThrow();
	}

	static InputStream sample() {
		return SarifParserTests.class.getResourceAsStream("/sarif/semgrep-sample.sarif");
	}

	private static InputStream stream(String content) {
		return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
	}

	private static String report(int findings, String message) {
		String result = "{\"ruleId\":\"r\",\"message\":{\"text\":\"" + message + "\"}}";
		return "{\"runs\":[{\"tool\":{\"driver\":{\"name\":\"t\"}},\"results\":["
				+ String.join(",", java.util.Collections.nCopies(findings, result)) + "]}]}";
	}
}
