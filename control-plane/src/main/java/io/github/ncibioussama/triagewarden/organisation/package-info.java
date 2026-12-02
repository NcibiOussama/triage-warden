/**
 * The clients of the platform. Each client is an organisation with members,
 * roles and invitations. Every API request is checked against the role of
 * the user in their current organisation.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Organisation")
package io.github.ncibioussama.triagewarden.organisation;
