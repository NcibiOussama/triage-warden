/**
 * Who is using the platform. Login is done by Keycloak; this module is the
 * login client ("backend for frontend"): it keeps the tokens on the server
 * and gives the browser only a session cookie that scripts cannot read.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Identity")
package io.github.ncibioussama.triagewarden.identity;
