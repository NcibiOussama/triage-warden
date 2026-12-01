package io.github.ncibioussama.triagewarden.triage;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import io.github.ncibioussama.triagewarden.agentruntime.AgentRuntime;
import io.github.ncibioussama.triagewarden.agentruntime.AgentRuntime.AgentRuntimeException;
import io.github.ncibioussama.triagewarden.agentruntime.AgentRuntime.TriageAnswer;
import io.github.ncibioussama.triagewarden.agentruntime.AgentRuntime.TriageRequest;
import io.github.ncibioussama.triagewarden.finding.Findings;
import io.github.ncibioussama.triagewarden.finding.Findings.FindingSnapshot;
import io.github.ncibioussama.triagewarden.llmgateway.LlmGateway;
import io.github.ncibioussama.triagewarden.settings.LlmProviderAccess;
import io.github.ncibioussama.triagewarden.settings.LlmProviders;
import io.github.ncibioussama.triagewarden.triage.TriageResult.TriageView;

@Service
class TriageService {

	private static final int MAX_REASON = 1000;

	private static final java.util.Set<String> CONTEXT_KINDS = java.util.Set.of("file", "method", "window", "snippet");

	private final Findings findings;

	private final LlmProviders providers;

	private final LlmGateway gateway;

	private final AgentRuntime agentRuntime;

	private final TriageResultRepository results;

	TriageService(Findings findings, LlmProviders providers, LlmGateway gateway, AgentRuntime agentRuntime,
			TriageResultRepository results) {
		this.findings = findings;
		this.providers = providers;
		this.gateway = gateway;
		this.agentRuntime = agentRuntime;
		this.results = results;
	}

	/** Not in a database transaction: the call to the LLM can take a minute. */
	TriageView triage(UUID findingId, String language) {
		FindingSnapshot finding = findings.find(findingId)
			.orElseThrow(() -> new TriageException(HttpStatus.NOT_FOUND, "not_found"));
		LlmProviderAccess provider = defaultProvider();

		TriageAnswer answer;
		try {
			answer = agentRuntime.triage(new TriageRequest(gateway.openSession(provider.id()),
					"fr".equals(language) ? "fr" : "en", finding.ruleId(), finding.message(),
					finding.severity().name(), finding.filePath(), finding.startLine(), finding.endLine(),
					finding.snippet(), finding.sourceContent()));
		}
		catch (AgentRuntimeException ex) {
			throw new TriageException(HttpStatus.BAD_GATEWAY, ex.code());
		}

		// The answer was written by a model. Check it like any outside input.
		Verdict verdict = Verdict.parse(answer.verdict())
			.orElseThrow(() -> new TriageException(HttpStatus.BAD_GATEWAY, "bad_model_output"));
		Integer confidence = answer.confidence();
		String reason = answer.reason() == null ? "" : answer.reason().strip();
		if (confidence == null || confidence < 0 || confidence > 100 || reason.isEmpty()) {
			throw new TriageException(HttpStatus.BAD_GATEWAY, "bad_model_output");
		}
		if (reason.length() > MAX_REASON) {
			reason = reason.substring(0, MAX_REASON);
		}

		TriageResult result = results.findById(findingId).orElseGet(() -> new TriageResult(findingId, finding.scanId()));
		String contextKind = CONTEXT_KINDS.contains(answer.contextKind()) ? answer.contextKind() : "snippet";
		int contextLines = answer.contextLines() == null ? 0 : Math.clamp(answer.contextLines(), 0, 100_000);
		result.record(verdict, confidence, reason, provider.name(), provider.model(), contextKind, contextLines,
				Instant.now());
		return results.save(result).view();
	}

	List<TriageView> ofScan(UUID scanId) {
		return results.findByScanId(scanId).stream().map(TriageResult::view).toList();
	}

	private LlmProviderAccess defaultProvider() {
		try {
			return providers.defaultProvider().orElseThrow(() -> new TriageException(HttpStatus.CONFLICT, "no_provider"));
		}
		catch (LlmProviders.AddressRefusedException ex) {
			throw new TriageException(HttpStatus.BAD_GATEWAY, "provider_address_refused");
		}
	}

	static class TriageException extends RuntimeException {

		private final HttpStatus status;

		TriageException(HttpStatus status, String code) {
			super(code);
			this.status = status;
		}

		HttpStatus status() {
			return status;
		}

		String code() {
			return getMessage();
		}
	}
}
