package io.github.ncibioussama.triagewarden.llmgateway;

import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import io.github.ncibioussama.triagewarden.activity.ActivityLog;
import io.github.ncibioussama.triagewarden.activity.ActivityLog.Level;
import io.github.ncibioussama.triagewarden.llmgateway.LlmSessions.SessionInfo;
import io.github.ncibioussama.triagewarden.organisation.OrganisationContext;
import io.github.ncibioussama.triagewarden.settings.LlmProviderAccess;
import io.github.ncibioussama.triagewarden.settings.LlmProviders;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import io.github.ncibioussama.triagewarden.organisation.AuditLog;

/**
 * The address the agent runtime calls. It is under /internal, which the web
 * server of the console does not forward, so a browser cannot reach it.
 */
@RestController
class LlmGatewayController {

	private static final String BEARER = "Bearer ";

	private final LlmSessions sessions;

	private final LlmProviders providers;

	private final ProviderCaller caller;

	private final ActivityLog activity;

	private final AuditLog audit;

	LlmGatewayController(LlmSessions sessions, LlmProviders providers, ProviderCaller caller, ActivityLog activity,
			AuditLog audit) {
		this.audit = audit;
		this.sessions = sessions;
		this.providers = providers;
		this.caller = caller;
		this.activity = activity;
	}

	record CompletionRequest(@NotBlank @Size(max = 20_000) String system, @NotBlank @Size(max = 60_000) String user,
			@Min(1) @Max(4096) int maxOutputTokens) {
	}

	record CompletionResponse(String text) {
	}

	@PostMapping("/internal/llm/complete")
	CompletionResponse complete(@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
			@Valid @RequestBody CompletionRequest request) {
		String token = authorization != null && authorization.startsWith(BEARER)
				? authorization.substring(BEARER.length()) : null;
		SessionInfo session = sessions.use(token).orElseThrow(() -> new LlmException("invalid_session"));
		// The call has no user: it works for the organisation of the session.
		try (OrganisationContext.Scope scope = OrganisationContext.enter(session.organisationId())) {
			return complete(session, request);
		}
	}

	private CompletionResponse complete(SessionInfo session, CompletionRequest request) {
		LlmProviderAccess provider;
		try {
			provider = providers.find(session.providerId()).orElseThrow(() -> new LlmException("provider_missing"));
		}
		catch (LlmProviders.AddressRefusedException ex) {
			log(session, Level.ERROR, "llm.failed", Map.of("reason", "provider_address_refused"));
			throw new LlmException("provider_address_refused");
		}
		// What is logged: who was called and how long it took. Never the prompt,
		// the answer or the key.
		log(session, Level.INFO, "llm.call", Map.of("provider", provider.name(), "model", provider.model()));
		// Which provider the agent runtime called, for which finding. Never the prompt.
		audit.recordSystem(AuditLog.AGENT_RUNTIME, "llm.call", provider.name(), Map.of("model", provider.model(),
				"finding", String.valueOf(session.findingId())));
		long started = System.nanoTime();
		try {
			String text = caller.complete(provider, request.system(), request.user(), request.maxOutputTokens());
			double seconds = Math.round((System.nanoTime() - started) / 100_000_000.0) / 10.0;
			log(session, Level.INFO, "llm.answer", Map.of("seconds", seconds));
			return new CompletionResponse(text);
		}
		catch (LlmException ex) {
			log(session, Level.ERROR, "llm.failed", Map.of("reason", ex.code()));
			throw ex;
		}
	}

	private void log(SessionInfo session, Level level, String code, Map<String, ?> params) {
		if (session.scanId() != null) {
			activity.record(session.scanId(), session.findingId(), level, code, params);
		}
	}

	@ExceptionHandler(LlmException.class)
	ResponseEntity<Map<String, String>> failed(LlmException ex) {
		HttpStatus status = ex.code().equals("invalid_session") ? HttpStatus.UNAUTHORIZED : HttpStatus.BAD_GATEWAY;
		return ResponseEntity.status(status).body(Map.of("code", ex.code()));
	}
}
