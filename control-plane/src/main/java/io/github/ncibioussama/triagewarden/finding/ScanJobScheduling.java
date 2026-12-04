package io.github.ncibioussama.triagewarden.finding;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns on the sweep that ends scan jobs whose worker went silent (ScanJobService). */
@Configuration
@EnableScheduling
class ScanJobScheduling {
}
