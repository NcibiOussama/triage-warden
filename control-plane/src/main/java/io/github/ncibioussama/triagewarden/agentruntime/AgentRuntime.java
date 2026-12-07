package io.github.ncibioussama.triagewarden.agentruntime;

/** The Python agent runtime, as the rest of the control plane sees it. */
public interface AgentRuntime {

	/** Never throws: an unreachable runtime is reported, not raised. */
	AgentRuntimeHealth health();

	/**
	 * Asks the runtime to triage one finding.
	 *
	 * @throws AgentRuntimeException when the runtime cannot give a verdict
	 */
	TriageAnswer triage(TriageRequest request);

	/**
	 * @param sessionToken lets the runtime ask the LLM gateway for calls; it is
	 * not an API key
	 * @param language the language to write the reason in, "en" or "fr"
	 * @param focus the theme item the scan looked for (roadmap B7), or null;
	 * written by Triage Warden, not taken from the report
	 * @param checklist what to check for that item; written by Triage Warden
	 */
	record TriageRequest(String sessionToken, String language, String ruleId, String message, String severity,
			String filePath, Integer startLine, Integer endLine, String snippet, String sourceContent, String focus,
			java.util.List<String> checklist, Web web) {

		@Override
		public String toString() {
			return "TriageRequest[ruleId=" + ruleId + ", sessionToken=<hidden>]";
		}
	}

	/**
	 * The request of a dynamic scan (roadmap B8): what the scanner sent to the
	 * running application and saw in its answer. Texts from the report.
	 */
	record Web(String method, String url, String param, String attack, String evidence) {
	}

	/**
	 * What the runtime answered. The caller must still check the values.
	 *
	 * @param contextKind what the model was shown: "file", "method", "window"
	 * or "snippet"
	 * @param contextLines how many lines of code that was
	 */
	record TriageAnswer(String verdict, Integer confidence, String reason, String contextKind,
			Integer contextLines) {
	}

	/** The runtime failed. The code is short and stable, for translation. */
	class AgentRuntimeException extends RuntimeException {

		public AgentRuntimeException(String code) {
			super(code);
		}

		public String code() {
			return getMessage();
		}
	}
}
