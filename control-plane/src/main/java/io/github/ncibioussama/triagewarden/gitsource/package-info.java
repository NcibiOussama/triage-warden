/**
 * Code from Git hosts (roadmap B4): an organisation connects GitHub through
 * our GitHub App, picks a repository and scans it. The code goes through the
 * same scan queue as a zip (B2); this module only fetches it.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Git source")
package io.github.ncibioussama.triagewarden.gitsource;
