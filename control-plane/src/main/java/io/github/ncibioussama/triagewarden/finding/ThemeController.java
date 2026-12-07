package io.github.ncibioussama.triagewarden.finding;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The lists a scan can look for (roadmap B7), for the console's picker. */
@RestController
class ThemeController {

	private final ThemeCatalog themes;

	ThemeController(ThemeCatalog themes) {
		this.themes = themes;
	}

	@GetMapping("/api/themes")
	List<ThemeListView> lists() {
		return themes.lists().stream().map(ThemeListView::of).toList();
	}
}
