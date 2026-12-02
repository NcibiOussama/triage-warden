package io.github.ncibioussama.triagewarden.organisation;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * Finds the organisation and the role of the logged-in user for every API
 * request, and gives the request that role (ROLE_OWNER, ROLE_ADMIN...). The
 * security rules then check the role for each address.
 *
 * The role is read from the database on every request and never kept in the
 * session: when an admin removes a member or changes a role, it counts from
 * the next request.
 *
 * The session keeps only which organisation the user has chosen. If the user
 * is no longer a member of it, the oldest of their organisations is used.
 */
@Component
public class OrganisationAccessFilter extends OncePerRequestFilter {

	static final String CHOSEN = "triagewarden.organisation";

	/** Request attribute: the current organisation is suspended. */
	public static final String SUSPENDED = "triagewarden.organisation.suspended";

	private final MembershipRepository memberships;

	/**
	 * Lazy: the filter is created while the web server starts, before the
	 * database is ready; the repository is needed only by the first request.
	 */
	OrganisationAccessFilter(@Lazy MembershipRepository memberships) {
		this.memberships = memberships;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return !request.getRequestURI().startsWith("/api/");
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		SecurityContext context = SecurityContextHolder.getContext();
		if (context.getAuthentication() instanceof OAuth2AuthenticationToken login
				&& login.getPrincipal() instanceof OidcUser user) {
			Optional<Membership> member = resolve(request.getSession(false), user.getSubject());
			if (member.isPresent() && member.get().getOrganisation().isSuspended()) {
				// Known, but suspended: no role, no data. Only /api/me still answers.
				request.setAttribute(CurrentMember.ATTRIBUTE, member.get().toCurrent());
				request.setAttribute(SUSPENDED, Boolean.TRUE);
			}
			else if (member.isPresent()) {
				CurrentMember current = member.get().toCurrent();
				request.setAttribute(CurrentMember.ATTRIBUTE, current);
				SecurityContextHolder.setContext(withRole(login, current.role()));
				// Every database connection of this request works for this
				// organisation only (row-level security).
				try (OrganisationContext.Scope scope = OrganisationContext.enter(current.organisationId())) {
					chain.doFilter(request, response);
				}
				return;
			}
		}
		chain.doFilter(request, response);
	}

	private Optional<Membership> resolve(HttpSession session, String subject) {
		Object chosen = session == null ? null : session.getAttribute(CHOSEN);
		if (chosen instanceof UUID organisationId) {
			Optional<Membership> member = memberships.findByOrganisationIdAndSubject(organisationId, subject);
			if (member.isPresent()) {
				return member;
			}
		}
		Optional<Membership> oldest = memberships.findFirstBySubjectOrderByCreatedAtAsc(subject);
		if (session != null) {
			if (oldest.isPresent()) {
				session.setAttribute(CHOSEN, oldest.get().getOrganisation().getId());
			}
			else {
				session.removeAttribute(CHOSEN);
			}
		}
		return oldest;
	}

	/** A copy of the login with the role added, for this request only. */
	private static SecurityContext withRole(OAuth2AuthenticationToken login, Role role) {
		List<GrantedAuthority> authorities = new ArrayList<>(login.getAuthorities());
		authorities.add(new SimpleGrantedAuthority(role.authority()));
		OAuth2AuthenticationToken withRole = new OAuth2AuthenticationToken(login.getPrincipal(), authorities,
				login.getAuthorizedClientRegistrationId());
		withRole.setDetails(login.getDetails());
		SecurityContext context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(withRole);
		return context;
	}

	/** The filter runs inside the security chain only, not a second time on its own. */
	@Configuration(proxyBeanMethods = false)
	static class NotAServletFilter {

		@Bean
		FilterRegistrationBean<OrganisationAccessFilter> organisationAccessFilterRegistration(
				OrganisationAccessFilter filter) {
			FilterRegistrationBean<OrganisationAccessFilter> registration = new FilterRegistrationBean<>(filter);
			registration.setEnabled(false);
			return registration;
		}
	}
}
