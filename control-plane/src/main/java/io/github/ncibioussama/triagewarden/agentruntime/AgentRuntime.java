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
	 */
	record TriageRequest(String sessionToken, String language, String ruleId, String message, String severity,
			String filePath, Integer startLine, String snippet) {

		@Override
		public String toString() {
			return "TriageRequest[ruleId=" + ruleId + ", sessionToken=<hidden>]";
		}
	}

	/** What the runtime answered. The caller must still check the values. */
	record TriageAnswer(String verdict, Integer confidence, String reason) {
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
