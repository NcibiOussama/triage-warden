package io.github.ncibioussama.triagewarden.triage;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import io.github.ncibioussama.triagewarden.organisation.OrganisationContext;
import io.github.ncibioussama.triagewarden.organisation.Organisations;
import io.github.ncibioussama.triagewarden.settings.LlmProviders;
import io.github.ncibioussama.triagewarden.triage.TriageService.TriageException;

/**
 * The model benchmark: managed by platform admins under /api/platform, and
 * its "top 5" readable by every signed-in user, since it holds no client
 * data. Everything runs for the platform organisation.
 */
@RestController
class BenchmarkController {

	private final BenchmarkService benchmark;

	private final Organisations organisations;

	private final LlmProviders providers;

	BenchmarkController(BenchmarkService benchmark, Organisations organisations, LlmProviders providers) {
		this.benchmark = benchmark;
		this.organisations = organisations;
		this.providers = providers;
	}

	record Overview(UUID organisationId, BenchmarkService.SetSummary set, List<LlmProviders.Choice> models,
			List<BenchmarkService.Run> runs) {
	}

	record StartRequest(UUID providerId) {
	}

	@GetMapping("/api/platform/benchmark")
	Overview overview(@AuthenticationPrincipal OidcUser admin) {
		UUID platform = organisations.platformOrganisation(admin);
		return asPlatform(platform,
				() -> new Overview(platform, benchmark.summary(), providers.choices(), benchmark.runs()));
	}

	@PostMapping("/api/platform/benchmark/set")
	BenchmarkService.SetSummary importSet(@AuthenticationPrincipal OidcUser admin,
			@RequestPart("sarif") MultipartFile sarif, @RequestPart(name = "source", required = false) MultipartFile source,
			@RequestPart("truth") MultipartFile truth, @RequestPart(name = "tricks", required = false) MultipartFile tricks) {
		UUID platform = organisations.platformOrganisation(admin);
		try (InputStream report = sarif.getInputStream();
				InputStream zip = source == null || source.isEmpty() ? null : source.getInputStream();
				InputStream answers = truth.getInputStream();
				InputStream cases = tricks == null || tricks.isEmpty() ? null : tricks.getInputStream()) {
			return asPlatform(platform, () -> benchmark.importSet(report, zip, answers, cases));
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	@PostMapping("/api/platform/benchmark/runs")
	BenchmarkService.Run start(@AuthenticationPrincipal OidcUser admin, @RequestBody StartRequest body) {
		UUID platform = organisations.platformOrganisation(admin);
		if (body.providerId() == null) {
			throw new TriageException(HttpStatus.NOT_FOUND, "provider_not_found");
		}
		return asPlatform(platform, () -> benchmark.start(body.providerId()));
	}

	/** The five best models of the platform benchmark: numbers only, for every signed-in user. */
	@GetMapping("/api/benchmark/top")
	List<BenchmarkService.Ranked> top() {
		return benchmark.top();
	}

	private static <T> T asPlatform(UUID platform, Supplier<T> work) {
		try (OrganisationContext.Scope scope = OrganisationContext.enter(platform)) {
			return work.get();
		}
	}

	@ExceptionHandler(TriageException.class)
	ResponseEntity<Map<String, String>> refused(TriageException ex) {
		return ResponseEntity.status(ex.status()).body(Map.of("code", ex.code()));
	}

	/** One run at a time, in the background: a run makes one LLM call per case. */
	@Configuration(proxyBeanMethods = false)
	static class Runner {

		@Bean(name = "benchmarkExecutor")
		Executor benchmarkExecutor() {
			ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
			executor.setCorePoolSize(1);
			executor.setMaxPoolSize(1);
			executor.setQueueCapacity(4);
			executor.setThreadNamePrefix("benchmark-");
			executor.initialize();
			return executor;
		}
	}
}
