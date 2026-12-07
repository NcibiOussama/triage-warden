package io.github.ncibioussama.triagewarden.finding;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads a SARIF 2.1.0 report.
 *
 * The file is untrusted input: anyone can write anything in it. So the parser
 * limits the number of findings, cuts long texts, and never follows a link or
 * a path found in the file. Texts are stored as plain text and the console
 * shows them as plain text.
 */
@Component
class SarifParser {

	static final int MAX_FINDINGS = 5000;

	static final int MAX_RULE = 300;

	static final int MAX_MESSAGE = 2000;

	private static final int MAX_PATH = 1000;

	private static final int MAX_SNIPPET = 4000;

	static final int MAX_TOOL = 100;

	private static final int MAX_CLASSES = 500;

	/** "CWE-89", "CWE-089: SQL…", "external/cwe/cwe-089" (CodeQL). */
	private static final Pattern CWE = Pattern.compile("(?i)\\bcwe[-_/ ]?0*(\\d{1,5})\\b");

	/** "OWASP-A05:2025-Injection", "OWASP-LLM01:2025 …", "owasp-api1:2023". */
	private static final Pattern OWASP = Pattern.compile("(?i)\\bowasp[-_ ]?(A|LLM|API)0*(\\d{1,2}):(\\d{4})");

	private final JsonMapper mapper;

	SarifParser(JsonMapper mapper) {
		this.mapper = mapper;
	}

	record ParsedScan(String tool, List<ParsedFinding> findings) {
	}

	/**
	 * @param classes what the rule says the finding is, for theme scans
	 * (roadmap B7): "CWE-89 OWASP-A05:2025 KIND-dependency", separated by spaces
	 * @param web the request of a dynamic scan (roadmap B8); null for a code scan
	 */
	record ParsedFinding(String ruleId, String message, Severity severity, String filePath, Integer startLine,
			Integer endLine, String snippet, String classes, Findings.WebRequest web) {
	}

	private record RuleInfo(String level, Double securitySeverity, Set<String> classes) {
	}

	ParsedScan parse(InputStream input) {
		JsonNode root;
		try {
			root = mapper.readTree(input);
		}
		catch (JacksonException ex) {
			throw FindingException.invalid("not_sarif");
		}
		JsonNode runs = root == null ? null : root.get("runs");
		// Roadmap B8: a ZAP report (its "traditional JSON" format) has sites, not runs.
		if (runs == null && root != null && root.has("site")) {
			return ZapParser.parse(root);
		}
		if (runs == null || !runs.isArray()) {
			throw FindingException.invalid("not_sarif");
		}
		String tool = null;
		List<ParsedFinding> findings = new ArrayList<>();
		for (JsonNode run : runs) {
			JsonNode driver = run.path("tool").path("driver");
			if (tool == null) {
				tool = text(driver.path("name"));
			}
			Map<String, RuleInfo> rules = rules(driver.path("rules"));
			for (JsonNode result : run.path("results")) {
				if (findings.size() >= MAX_FINDINGS) {
					throw FindingException.invalid("too_many_findings");
				}
				findings.add(finding(result, rules));
			}
		}
		return new ParsedScan(cut(tool == null ? "unknown" : tool, MAX_TOOL), findings);
	}

	private static Map<String, RuleInfo> rules(JsonNode rules) {
		Map<String, RuleInfo> byId = new HashMap<>();
		for (JsonNode rule : rules) {
			String id = text(rule.path("id"));
			if (id != null) {
				byId.put(id, new RuleInfo(text(rule.path("defaultConfiguration").path("level")),
						number(rule.path("properties").path("security-severity")), classes(rule.path("properties"))));
			}
		}
		return byId;
	}

	private static ParsedFinding finding(JsonNode result, Map<String, RuleInfo> rules) {
		String ruleId = text(result.path("ruleId"));
		if (ruleId == null) {
			ruleId = text(result.path("rule").path("id"));
		}
		RuleInfo rule = ruleId == null ? null : rules.get(ruleId);
		String level = text(result.path("level"));
		if (level == null && rule != null) {
			level = rule.level();
		}
		Severity severity = Severity.of(level, rule == null ? null : rule.securitySeverity());

		JsonNode location = result.path("locations").path(0).path("physicalLocation");
		JsonNode region = location.path("region");
		String message = text(result.path("message").path("text"));
		Set<String> classes = new TreeSet<>(classes(result.path("properties")));
		if (rule != null) {
			classes.addAll(rule.classes());
		}
		return new ParsedFinding(cut(ruleId == null ? "unknown" : ruleId, MAX_RULE),
				cut(message == null ? "" : message, MAX_MESSAGE), severity,
				cut(text(location.path("artifactLocation").path("uri")), MAX_PATH), line(region.path("startLine")),
				line(region.path("endLine")), cut(text(region.path("snippet").path("text")), MAX_SNIPPET),
				joined(classes), null);
	}

	/**
	 * What a rule's tags say the finding is (roadmap B7). Opengrep with
	 * GitLab's rules writes "CWE-89" and "OWASP-A05:2025-Injection"; Trivy
	 * writes "vulnerability", "secret" or "misconfiguration". Anything else
	 * is ignored, so a report cannot invent classes.
	 */
	static Set<String> classes(JsonNode properties) {
		Set<String> found = new TreeSet<>();
		List<String> texts = new ArrayList<>();
		for (JsonNode tag : properties.path("tags")) {
			String value = text(tag);
			if (value != null && texts.size() < 50) {
				texts.add(value.length() > 200 ? value.substring(0, 200) : value);
			}
		}
		String cwe = text(properties.path("cwe"));
		if (cwe != null) {
			texts.add(cwe.length() > 200 ? cwe.substring(0, 200) : cwe);
		}
		for (String value : texts) {
			Matcher number = CWE.matcher(value);
			while (number.find()) {
				found.add("CWE-" + Integer.parseInt(number.group(1)));
			}
			Matcher owasp = OWASP.matcher(value);
			while (owasp.find()) {
				found.add("OWASP-" + owasp.group(1).toUpperCase(java.util.Locale.ROOT)
						+ String.format("%02d", Integer.parseInt(owasp.group(2))) + ":" + owasp.group(3));
			}
			switch (value.toLowerCase(java.util.Locale.ROOT)) {
				case "vulnerability" -> found.add("KIND-dependency");
				case "secret" -> {
					found.add("KIND-secret");
					found.add("CWE-798");
				}
				case "misconfiguration" -> found.add("KIND-misconfiguration");
				default -> {
				}
			}
		}
		return found;
	}

	static String joined(Set<String> classes) {
		StringBuilder out = new StringBuilder();
		for (String value : classes) {
			if (out.length() + value.length() + 1 > MAX_CLASSES) {
				break;
			}
			out.append(out.isEmpty() ? "" : " ").append(value);
		}
		return out.toString();
	}

	static String text(JsonNode node) {
		if (!node.isString()) {
			return null;
		}
		String value = node.stringValue().strip();
		return value.isEmpty() ? null : value;
	}

	/** A number, also when the file writes it as text, as Semgrep does ("7.5"). */
	private static Double number(JsonNode node) {
		if (node.isNumber()) {
			return node.doubleValue();
		}
		String value = text(node);
		if (value == null) {
			return null;
		}
		try {
			return Double.valueOf(value);
		}
		catch (NumberFormatException ex) {
			return null;
		}
	}

	private static Integer line(JsonNode node) {
		return node.isIntegralNumber() && node.canConvertToInt() && node.intValue() > 0 ? node.intValue() : null;
	}

	static String cut(String value, int max) {
		return value == null || value.length() <= max ? value : value.substring(0, max);
	}
}
