package io.github.ncibioussama.triagewarden.triage;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import io.github.ncibioussama.triagewarden.activity.ActivityLog;
import io.github.ncibioussama.triagewarden.activity.ActivityLog.Level;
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
import io.github.ncibioussama.triagewarden.organisation.AuditLog;

@Service
class TriageService {

	private static final int MAX_REASON = 1000;

	private static final java.util.Set<String> CONTEXT_KINDS = java.util.Set.of("file", "method", "window", "snippet");

	private final Findings findings;

	private final LlmProviders providers;

	private final LlmGateway gateway;

	private final AgentRuntime agentRuntime;

	private final TriageResultRepository results;

	private final ActivityLog activity;

	private final AuditLog audit;

	/** Off only in tests that are not about the levels. */
	@org.springframework.beans.factory.annotation.Value("${triagewarden.qualification.enforce:true}")
	private boolean enforceLevels = true;

	TriageService(Findings findings, LlmProviders providers, LlmGateway gateway, AgentRuntime agentRuntime,
			TriageResultRepository results, ActivityLog activity, AuditLog audit) {
		this.audit = audit;
		this.findings = findings;
		this.providers = providers;
		this.gateway = gateway;
		this.agentRuntime = agentRuntime;
		this.results = results;
		this.activity = activity;
	}

	/** Not in a database transaction: the call to the LLM can take a minute. */
	TriageView triage(UUID findingId, String language) {
		FindingSnapshot finding = findings.find(findingId)
			.orElseThrow(() -> new TriageException(HttpStatus.NOT_FOUND, "not_found"));
		return triage(finding, language, null);
	}

	/**
	 * The same path with a chosen provider instead of the default one: used by
	 * the benchmark, so it measures exactly what clients get.
	 */
	TriageView triage(FindingSnapshot finding, String language, ChosenProvider chosen) {
		UUID findingId = finding.id();
		String location = finding.filePath() == null ? "?"
				: finding.filePath() + (finding.startLine() == null ? "" : ":" + finding.startLine());
		activity.record(finding.scanId(), findingId, Level.INFO, "triage.started",
				java.util.Map.of("rule", finding.ruleId(), "location", location));
		try {
			TriageView view = run(finding, language, chosen);
			activity.record(finding.scanId(), findingId, Level.SUCCESS, "triage.verdict",
					java.util.Map.of("verdict", view.verdict().name(), "confidence", view.confidence()));
			audit.record("triage.done", finding.ruleId(), java.util.Map.of("location", location, "verdict",
					view.verdict().name(), "confidence", view.confidence(), "model", view.model()));
			return view;
		}
		catch (TriageException ex) {
			activity.record(finding.scanId(), findingId, Level.ERROR, "triage.failed",
					java.util.Map.of("reason", ex.code()));
			audit.record("triage.failed", finding.ruleId(), java.util.Map.of("location", location, "reason", ex.code()));
			throw ex;
		}
	}

	/**
	 * A provider chosen instead of the default one, and the organisation that
	 * owns it: the benchmark (the platform's own) or a qualification (a client's).
	 */
	record ChosenProvider(LlmProviderAccess access, UUID organisationId) {
	}

	private TriageView run(FindingSnapshot finding, String language, ChosenProvider chosen) {
		UUID findingId = finding.id();
		LlmProviderAccess provider = chosen != null ? chosen.access() : defaultProvider();
		// The benchmark and the qualifications measure models: only a client's
		// own triage is held to the level of its provider.
		String modelLevel = chosen != null ? null : allowedLevel(provider);
		UUID providerOrganisation = chosen != null ? chosen.organisationId()
				: io.github.ncibioussama.triagewarden.organisation.OrganisationContext.current().orElseThrow();
		// A quick refusal with a clear message; the gateway checks each call again,
		// on the meter of the provider's organisation.
		if (chosen == null && gateway.tokensLeftThisMonth() <= 0) {
			throw new TriageException(HttpStatus.TOO_MANY_REQUESTS, "budget_exceeded");
		}

		TriageAnswer answer;
		try {
			answer = agentRuntime.triage(new TriageRequest(
					gateway.openSession(providerOrganisation, provider.id(), finding.scanId(), findingId),
					"fr".equals(language) ? "fr" : "en", finding.ruleId(), finding.message(),
					finding.severity().name(), finding.filePath(), finding.startLine(), finding.endLine(),
					finding.snippet(), finding.sourceContent(), finding.focus(), finding.checklist(),
					finding.web() == null ? null
							: new AgentRuntime.Web(finding.web().method(), finding.web().url(), finding.web().param(),
									finding.web().attack(), finding.web().evidence())));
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
		activity.record(finding.scanId(), findingId, Level.INFO, "triage.context",
				java.util.Map.of("kind", contextKind, "lines", contextLines));
		result.record(verdict, confidence, reason, provider.name(), provider.model(), contextKind, contextLines,
				Instant.now(), modelLevel);
		return results.save(result).view();
	}

	List<TriageView> ofScan(UUID scanId) {
		return results.findByScanId(scanId).stream().map(TriageResult::view).toList();
	}

	/**
	 * The level of the provider, when it may triage: never a BLOCKED one, and
	 * one below the bar (ALLOWED) or not measured only after an admin accepted
	 * the risk.
	 */
	private String allowedLevel(LlmProviderAccess provider) {
		LlmProviders.Standing standing = providers.standing(provider.id())
			.orElse(new LlmProviders.Standing("UNMEASURED", false));
		if (!enforceLevels) {
			return standing.level();
		}
		if ("BLOCKED".equals(standing.level())) {
			throw new TriageException(HttpStatus.CONFLICT, "model_blocked");
		}
		if (!"RECOMMENDED".equals(standing.level()) && !standing.warningAccepted()) {
			throw new TriageException(HttpStatus.CONFLICT, "model_unconfirmed");
		}
		return standing.level();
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
