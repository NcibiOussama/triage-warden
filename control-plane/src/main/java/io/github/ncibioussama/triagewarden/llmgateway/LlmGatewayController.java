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

import io.github.ncibioussama.triagewarden.settings.LlmProviderAccess;
import io.github.ncibioussama.triagewarden.settings.LlmProviders;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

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

	LlmGatewayController(LlmSessions sessions, LlmProviders providers, ProviderCaller caller) {
		this.sessions = sessions;
		this.providers = providers;
		this.caller = caller;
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
		UUID providerId = sessions.use(token).orElseThrow(() -> new LlmException("invalid_session"));
		LlmProviderAccess provider;
		try {
			provider = providers.find(providerId).orElseThrow(() -> new LlmException("provider_missing"));
		}
		catch (LlmProviders.AddressRefusedException ex) {
			throw new LlmException("provider_address_refused");
		}
		return new CompletionResponse(
				caller.complete(provider, request.system(), request.user(), request.maxOutputTokens()));
	}

	@ExceptionHandler(LlmException.class)
	ResponseEntity<Map<String, String>> failed(LlmException ex) {
		HttpStatus status = ex.code().equals("invalid_session") ? HttpStatus.UNAUTHORIZED : HttpStatus.BAD_GATEWAY;
		return ResponseEntity.status(status).body(Map.of("code", ex.code()));
	}
}
