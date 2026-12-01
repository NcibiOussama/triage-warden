package io.github.ncibioussama.triagewarden.finding;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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

	private static final int MAX_RULE = 300;

	private static final int MAX_MESSAGE = 2000;

	private static final int MAX_PATH = 1000;

	private static final int MAX_SNIPPET = 4000;

	private static final int MAX_TOOL = 100;

	private final JsonMapper mapper;

	SarifParser(JsonMapper mapper) {
		this.mapper = mapper;
	}

	record ParsedScan(String tool, List<ParsedFinding> findings) {
	}

	record ParsedFinding(String ruleId, String message, Severity severity, String filePath, Integer startLine,
			Integer endLine, String snippet) {
	}

	private record RuleInfo(String level, Double securitySeverity) {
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
						number(rule.path("properties").path("security-severity"))));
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
		return new ParsedFinding(cut(ruleId == null ? "unknown" : ruleId, MAX_RULE),
				cut(message == null ? "" : message, MAX_MESSAGE), severity,
				cut(text(location.path("artifactLocation").path("uri")), MAX_PATH), line(region.path("startLine")),
				line(region.path("endLine")), cut(text(region.path("snippet").path("text")), MAX_SNIPPET));
	}

	private static String text(JsonNode node) {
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

	private static String cut(String value, int max) {
		return value == null || value.length() <= max ? value : value.substring(0, max);
	}
}
