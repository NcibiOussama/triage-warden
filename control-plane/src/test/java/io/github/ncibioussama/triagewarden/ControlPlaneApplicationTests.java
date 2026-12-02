package io.github.ncibioussama.triagewarden;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import io.github.ncibioussama.triagewarden.testsupport.TestInfraConfig;

@SpringBootTest
@Import(TestInfraConfig.class)
class ControlPlaneApplicationTests {

	@Test
	void contextLoads() {
	}

}
