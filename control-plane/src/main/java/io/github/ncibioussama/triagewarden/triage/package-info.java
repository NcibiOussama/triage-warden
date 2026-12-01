/**
 * Decides, with an LLM, whether a finding is a real vulnerability.
 *
 * This module only coordinates: it reads the finding, opens a session on the
 * LLM gateway, asks the agent runtime for a verdict, checks the answer and
 * saves it.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Triage")
package io.github.ncibioussama.triagewarden.triage;
