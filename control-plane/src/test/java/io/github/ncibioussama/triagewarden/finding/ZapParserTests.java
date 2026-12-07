package io.github.ncibioussama.triagewarden.finding;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

/** Roadmap B8a: reading a ZAP report, an untrusted file. */
class ZapParserTests {

	private final SarifParser parser = new SarifParser(JsonMapper.builder().build());

	@Test
	void readsAnAlertPerInstanceWithItsRequest() {
		var scan = parse("""
				{"@programName":"ZAP","@version":"2.16.1","site":[{"@name":"https://a.test","alerts":[
				  {"pluginid":"40012","alertRef":"40012","name":"Cross Site Scripting (Reflected)","riskcode":"3",
				   "desc":"<p>Cross-site Scripting (XSS) is an &lt;b&gt;attack&lt;/b&gt;.</p>\\n<p>Second.</p>",
				   "cweid":"79","instances":[
				    {"uri":"https://a.test/search?q=x","method":"get","param":"q","attack":"<script>alert(1)</script>",
				     "evidence":"<script>alert(1)</script>"},
				    {"uri":"https://a.test/find","method":"POST","param":"term","attack":"x","evidence":"x"}]}]}]}""");

		assertThat(scan.tool()).isEqualTo("ZAP 2.16.1");
		assertThat(scan.findings()).hasSize(2);
		var first = scan.findings().get(0);
		assertThat(first.ruleId()).isEqualTo("zap.40012");
		assertThat(first.severity()).isEqualTo(Severity.HIGH);
		assertThat(first.message()).isEqualTo("Cross Site Scripting (Reflected). Cross-site Scripting (XSS) is an <b>attack</b>. Second.");
		assertThat(first.classes()).isEqualTo("CWE-79");
		assertThat(first.filePath()).isNull();
		assertThat(first.web()).isEqualTo(new Findings.WebRequest("GET", "https://a.test/search?q=x", "q",
				"<script>alert(1)</script>", "<script>alert(1)</script>"));
		assertThat(scan.findings().get(1).web().method()).isEqualTo("POST");
	}

	@Test
	void keepsOnlySafeIdsMethodsAndClasses() {
		var finding = parse("""
				{"site":{"@name":"https://a.test","alerts":[
				  {"pluginid":"../../etc","name":"x","riskcode":"9","cweid":"-1",
				   "instances":[{"uri":"https://a.test/","method":"GET /admin HTTP/1.1","param":""}]}]}}""")
			.findings()
			.get(0);

		assertThat(finding.ruleId()).isEqualTo("zap.unknown");
		assertThat(finding.web().method()).isNull();
		assertThat(finding.web().param()).isNull();
		assertThat(finding.classes()).isEmpty();
		assertThat(finding.severity()).isEqualTo(Severity.LOW);
	}

	@Test
	void anAlertWithoutInstancesIsAboutTheSite() {
		var finding = parse("""
				{"site":[{"@name":"https://a.test","alerts":[{"pluginid":"10020","name":"x","riskcode":"2"}]}]}""")
			.findings()
			.get(0);

		assertThat(finding.web().url()).isEqualTo("https://a.test");
		assertThat(finding.severity()).isEqualTo(Severity.MEDIUM);
	}

	@Test
	void limitsTheNumberOfAlerts() {
		String instance = "{\"uri\":\"https://a.test/\",\"method\":\"GET\"},";
		String many = instance.repeat(SarifParser.MAX_FINDINGS + 1);
		String report = "{\"site\":[{\"alerts\":[{\"pluginid\":\"1\",\"instances\":[" + many.substring(0,
				many.length() - 1) + "]}]}]}";

		assertThatThrownBy(() -> parse(report)).isInstanceOf(FindingException.class)
			.hasMessageContaining("too_many_findings");
	}

	@Test
	void aDastAlertIsTheSameOnAnotherHostIdOrQuery() {
		assertThat(FindingTracker.path("https://shop.test/api/products/12?sort=name")).isEqualTo("/api/products/{id}");
		assertThat(FindingTracker.path("http://staging:8080/api/products/99#top")).isEqualTo("/api/products/{id}");
		assertThat(FindingTracker.path("https://a.test/users/3f2a1b4c-0d9e-4f8a-9b7c-1a2b3c4d5e6f/edit"))
			.isEqualTo("/users/{id}/edit");
		assertThat(FindingTracker.path("https://a.test")).isEqualTo("/");
		assertThat(FindingTracker.path("/login;jsessionid=ABC")).isEqualTo("/login");
	}

	private SarifParser.ParsedScan parse(String json) {
		return parser.parse(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
	}
}
