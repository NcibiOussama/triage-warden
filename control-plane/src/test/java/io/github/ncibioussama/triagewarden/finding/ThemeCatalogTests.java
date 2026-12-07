package io.github.ncibioussama.triagewarden.finding;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

/** Roadmap B7: the theme lists, and how a finding's rule tags become classes. */
class ThemeCatalogTests {

	private final ThemeCatalog catalog;

	ThemeCatalogTests() throws Exception {
		catalog = new ThemeCatalog(JsonMapper.builder().build());
	}

	@Test
	void loadsTheFourListsWithTheOwaspTop10First() {
		assertThat(catalog.lists()).extracting(ThemeCatalog.ThemeList::id)
			.startsWith(ThemeCatalog.DEFAULT_LIST)
			.containsExactlyInAnyOrder("owasp-top10-2025", "owasp-llm-top10-2025", "owasp-api-top10-2023",
					"cwe-top25-2024");
		assertThat(catalog.find("cwe-top25-2024").orElseThrow().list().items()).hasSize(25);
		// Every item has a checklist for the agent.
		catalog.lists().forEach((list) -> list.items().forEach((item) -> assertThat(item.checklist()).isNotEmpty()));
	}

	@Test
	void findsAListOrOneOfItsItemsAndNothingElse() {
		assertThat(catalog.find("owasp-llm-top10-2025/LLM01").orElseThrow().item().title())
			.isEqualTo("Prompt Injection");
		assertThat(catalog.find("owasp-top10-2025").orElseThrow().key()).isEqualTo("owasp-top10-2025");
		assertThat(catalog.find("owasp-top10-2025/A99")).isEmpty();
		assertThat(catalog.find("made-up")).isEmpty();
		assertThat(catalog.find("")).isEmpty();
		assertThat(catalog.orDefault(null).list().id()).isEqualTo(ThemeCatalog.DEFAULT_LIST);
	}

	@Test
	void groupsAFindingUnderEveryItemItBelongsTo() {
		ThemeCatalog.Theme top10 = catalog.find("owasp-top10-2025").orElseThrow();

		// The 2025 tag, or only the 2021 one (A03:2021 was Injection), or only the CWE.
		assertThat(top10.itemsOf(Set.of("OWASP-A05:2025"))).extracting(ThemeCatalog.Item::id).containsExactly("A05");
		assertThat(top10.itemsOf(Set.of("OWASP-A03:2021"))).extracting(ThemeCatalog.Item::id).containsExactly("A05");
		assertThat(top10.itemsOf(Set.of("CWE-89"))).extracting(ThemeCatalog.Item::id).containsExactly("A05");
		// A03:2025 is the supply chain: a vulnerable library.
		assertThat(top10.itemsOf(Set.of("KIND-dependency"))).extracting(ThemeCatalog.Item::id).containsExactly("A03");
		assertThat(top10.itemsOf(Set.of("CWE-1"))).isEmpty();
		// An item theme keeps only its own item.
		assertThat(catalog.find("owasp-top10-2025/A01").orElseThrow().itemsOf(Set.of("CWE-89"))).isEmpty();
	}

	@Test
	void groupsTheFindingsOfOurOwnLlmRulesUnderTheirItem() {
		// The tags our Opengrep rules write (roadmap B7b), as the scanner gives them.
		Set<String> injection = SarifParser.classes(JsonMapper.builder().build().readTree("""
				{"tags":["CWE-1427","OWASP-LLM01:2025-Prompt Injection","security"]}"""));
		Set<String> output = Set.of("CWE-1426", "OWASP-LLM05:2025");
		ThemeCatalog.Theme llm = catalog.find("owasp-llm-top10-2025").orElseThrow();

		assertThat(injection).containsExactlyInAnyOrder("CWE-1427", "OWASP-LLM01:2025");
		assertThat(llm.itemsOf(injection)).extracting(ThemeCatalog.Item::id).containsExactly("LLM01");
		assertThat(llm.itemsOf(output)).extracting(ThemeCatalog.Item::id).containsExactly("LLM05");
	}

	@Test
	void readsTheClassesFromTheTagsOfEachScanner() {
		String sarif = """
				{"runs":[{"tool":{"driver":{"name":"t","rules":[
				  {"id":"og","properties":{"tags":["CWE-89","OWASP-A05:2025-Injection","OWASP-A3:2017-x","security"]}},
				  {"id":"trivy-cve","properties":{"tags":["vulnerability","security","HIGH"]}},
				  {"id":"trivy-secret","properties":{"tags":["secret","security"]}},
				  {"id":"codeql","properties":{"tags":["external/cwe/cwe-079","owasp-llm1:2025"]}},
				  {"id":"made-up","properties":{"tags":["KIND-dependency","OWASP-A05:2025-x CWE-78 ; drop table"]}}
				]}},"results":[
				  {"ruleId":"og","message":{"text":"m"}},
				  {"ruleId":"trivy-cve","message":{"text":"m"}},
				  {"ruleId":"trivy-secret","message":{"text":"m"}},
				  {"ruleId":"codeql","message":{"text":"m"}},
				  {"ruleId":"made-up","message":{"text":"m"}}
				]}]}""";
		var findings = new SarifParser(JsonMapper.builder().build())
			.parse(new ByteArrayInputStream(sarif.getBytes(StandardCharsets.UTF_8)))
			.findings();

		assertThat(findings.get(0).classes()).isEqualTo("CWE-89 OWASP-A03:2017 OWASP-A05:2025");
		assertThat(findings.get(1).classes()).isEqualTo("KIND-dependency");
		assertThat(findings.get(2).classes()).isEqualTo("CWE-798 KIND-secret");
		assertThat(findings.get(3).classes()).isEqualTo("CWE-79 OWASP-LLM01:2025");
		// A tag cannot write a class directly: only CWE and OWASP patterns and the three scanner kinds are read.
		assertThat(findings.get(4).classes()).isEqualTo("CWE-78 OWASP-A05:2025");
	}
}
