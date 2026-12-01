package io.github.ncibioussama.triagewarden;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

class ModularityTests {

	/** Fails when a module uses the internals of another module. */
	@Test
	void modulesRespectTheirBorders() {
		ApplicationModules.of(ControlPlaneApplication.class).verify();
	}
}
