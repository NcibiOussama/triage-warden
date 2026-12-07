package io.github.ncibioussama.triagewarden.finding;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;

/**
 * Reads an OWASP ZAP report in its "traditional JSON" format (roadmap B8).
 *
 * <pre>
 * site[] ── alerts[] ── instances[]    one finding per instance
 *              │            uri, method, param, attack, evidence
 *              └ pluginid, name, riskcode, desc, cweid
 * </pre>
 *
 * Like a SARIF file, the report is untrusted: texts are cut, HTML is turned
 * into plain text, the number of findings is limited, and no URL in it is
 * ever opened.
 */
final class ZapParser {

	static final int MAX_URL = 2000;

	static final int MAX_PARAM = 300;

	static final int MAX_ATTACK = 2000;

	static final int MAX_EVIDENCE = 2000;

	private static final Pattern METHOD = Pattern.compile("[A-Z]{1,10}");

	private static final Pattern TAG = Pattern.compile("<[^>]*>");

	private static final Pattern ID = Pattern.compile("[A-Za-z0-9-]{1,40}");

	private ZapParser() {
	}

	static SarifParser.ParsedScan parse(JsonNode root) {
		List<SarifParser.ParsedFinding> findings = new ArrayList<>();
		for (JsonNode site : list(root.path("site"))) {
			String siteName = SarifParser.text(site.path("@name"));
			for (JsonNode alert : list(site.path("alerts"))) {
				List<JsonNode> instances = list(alert.path("instances"));
				if (instances.isEmpty()) {
					// Very old reports have no instances: the alert is about the site.
					add(findings, alert, null, siteName);
				}
				for (JsonNode instance : instances) {
					add(findings, alert, instance, siteName);
				}
			}
		}
		String program = SarifParser.text(root.path("@programName"));
		String version = SarifParser.text(root.path("@version"));
		String tool = (program == null ? "ZAP" : program) + (version == null ? "" : " " + version);
		return new SarifParser.ParsedScan(SarifParser.cut(tool, SarifParser.MAX_TOOL), findings);
	}

	private static void add(List<SarifParser.ParsedFinding> findings, JsonNode alert, JsonNode instance,
			String siteName) {
		if (findings.size() >= SarifParser.MAX_FINDINGS) {
			throw FindingException.invalid("too_many_findings");
		}
		JsonNode where = instance == null ? alert : instance;
		String url = SarifParser.text(where.path("uri"));
		String method = SarifParser.text(where.path("method"));
		method = method == null ? null : method.toUpperCase(Locale.ROOT);
		Findings.WebRequest web = new Findings.WebRequest(
				method != null && METHOD.matcher(method).matches() ? method : null,
				SarifParser.cut(url == null ? siteName : url, MAX_URL),
				SarifParser.cut(SarifParser.text(where.path("param")), MAX_PARAM),
				SarifParser.cut(SarifParser.text(where.path("attack")), MAX_ATTACK),
				SarifParser.cut(SarifParser.text(where.path("evidence")), MAX_EVIDENCE));

		String name = SarifParser.text(alert.path("name"));
		if (name == null) {
			name = SarifParser.text(alert.path("alert"));
		}
		String description = plain(SarifParser.text(alert.path("desc")));
		String message = name == null ? "" : name;
		if (description != null) {
			message = message.isEmpty() ? description : message + ". " + description;
		}

		String ref = SarifParser.text(alert.path("alertRef"));
		if (ref == null) {
			ref = idText(alert.path("pluginid"));
		}
		String ruleId = "zap." + (ref != null && ID.matcher(ref).matches() ? ref : "unknown");

		Integer cwe = number(alert.path("cweid"));
		String classes = cwe != null && cwe > 0 && cwe < 100_000 ? "CWE-" + cwe : "";

		findings.add(new SarifParser.ParsedFinding(SarifParser.cut(ruleId, SarifParser.MAX_RULE),
				SarifParser.cut(message, SarifParser.MAX_MESSAGE), severity(number(alert.path("riskcode"))), null,
				null, null, null, classes, web));
	}

	/** ZAP's risk: 3 high, 2 medium, 1 low, 0 informational. */
	static Severity severity(Integer riskcode) {
		if (riskcode == null) {
			return Severity.MEDIUM;
		}
		return switch (riskcode) {
			case 3 -> Severity.HIGH;
			case 2 -> Severity.MEDIUM;
			default -> Severity.LOW;
		};
	}

	/** ZAP writes HTML in its descriptions; we keep plain text. */
	static String plain(String html) {
		if (html == null) {
			return null;
		}
		String text = TAG.matcher(html).replaceAll(" ")
			.replace("&lt;", "<")
			.replace("&gt;", ">")
			.replace("&quot;", "\"")
			.replace("&#39;", "'")
			.replace("&amp;", "&")
			.replaceAll("\\s+", " ")
			.strip();
		return text.isEmpty() ? null : text;
	}

	/** An array, or a single object as an array of one (some writers do that). */
	private static List<JsonNode> list(JsonNode node) {
		List<JsonNode> items = new ArrayList<>();
		if (node.isArray()) {
			node.forEach(items::add);
		}
		else if (node.isObject()) {
			items.add(node);
		}
		return items;
	}

	/** ZAP writes numbers as text: "3", "89", "-1". */
	private static Integer number(JsonNode node) {
		String value = idText(node);
		if (value == null) {
			return null;
		}
		try {
			return Integer.valueOf(value);
		}
		catch (NumberFormatException ex) {
			return null;
		}
	}

	private static String idText(JsonNode node) {
		if (node.isIntegralNumber() && node.canConvertToInt()) {
			return Integer.toString(node.intValue());
		}
		String value = SarifParser.text(node);
		return value == null || value.length() > 40 ? null : value;
	}
}
