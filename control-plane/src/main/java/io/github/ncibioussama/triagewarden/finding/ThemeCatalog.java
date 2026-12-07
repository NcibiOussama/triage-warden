package io.github.ncibioussama.triagewarden.finding;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The lists a client can scan for (roadmap B7): OWASP Top 10, OWASP Top 10
 * for LLM Applications, OWASP API Security Top 10 and CWE Top 25.
 *
 * <pre>
 * rule tags ──► finding classes: "CWE-89 OWASP-A05:2025 KIND-dependency"
 * list item "A05 Injection" matches: OWASP-A05:2025, OWASP-A03:2021, CWE-89, …
 * a finding belongs to an item when one of its classes is in the item's "match"
 * </pre>
 *
 * The lists are data files in resources/themes, one per edition: a new
 * edition is a new file. Their texts are the official English names; the
 * checklists are for the triage agent, not shown to people.
 */
@Component
public class ThemeCatalog {

	/** Findings of a report without a theme are grouped with this list. */
	public static final String DEFAULT_LIST = "owasp-top10-2025";

	private static final Pattern ID = Pattern.compile("[a-z0-9-]{1,50}");

	private static final Pattern ITEM_ID = Pattern.compile("[A-Za-z0-9-]{1,20}");

	/** One item of a list, such as "A05 Injection" or "LLM01 Prompt Injection". */
	public record Item(String id, String title, Set<String> match, List<String> checklist) {

		boolean matches(Set<String> classes) {
			return classes.stream().anyMatch(match::contains);
		}
	}

	public record ThemeList(String id, String title, String edition, String source, List<Item> items) {

		Optional<Item> item(String itemId) {
			return items.stream().filter((item) -> item.id().equals(itemId)).findFirst();
		}
	}

	/** A theme a scan looks for: a whole list, or one item of it (itemId not null). */
	public record Theme(ThemeList list, Item item) {

		public String key() {
			return item == null ? list.id() : list.id() + "/" + item.id();
		}

		/** The items a finding belongs to, in the order of the list; only the chosen one for an item theme. */
		public List<Item> itemsOf(Set<String> classes) {
			return list.items()
				.stream()
				.filter((candidate) -> (item == null || candidate == item) && candidate.matches(classes))
				.toList();
		}
	}

	private final Map<String, ThemeList> lists;

	ThemeCatalog(JsonMapper json) throws IOException {
		Map<String, ThemeList> loaded = new LinkedHashMap<>();
		Resource[] files = new PathMatchingResourcePatternResolver().getResources("classpath:themes/*.json");
		Arrays.sort(files, Comparator.comparing(Resource::getFilename));
		for (Resource file : files) {
			try (InputStream in = file.getInputStream()) {
				ThemeList list = read(json.readTree(in));
				if (loaded.put(list.id(), list) != null) {
					throw new IllegalStateException("Two theme lists have the id " + list.id());
				}
			}
		}
		if (!loaded.containsKey(DEFAULT_LIST)) {
			throw new IllegalStateException("The theme list " + DEFAULT_LIST + " is missing");
		}
		this.lists = Map.copyOf(loaded);
	}

	/** Every list, the default one first. */
	public List<ThemeList> lists() {
		List<ThemeList> all = new ArrayList<>(lists.values());
		all.sort(Comparator.comparing((ThemeList list) -> !list.id().equals(DEFAULT_LIST)).thenComparing(ThemeList::title));
		return all;
	}

	/** A theme from its key ("owasp-top10-2025" or "owasp-top10-2025/A05"); empty if unknown. */
	public Optional<Theme> find(String key) {
		if (key == null || key.isBlank()) {
			return Optional.empty();
		}
		String[] parts = key.strip().split("/", 2);
		ThemeList list = lists.get(parts[0]);
		if (list == null) {
			return Optional.empty();
		}
		if (parts.length == 1) {
			return Optional.of(new Theme(list, null));
		}
		return list.item(parts[1]).map((item) -> new Theme(list, item));
	}

	/** The theme of a scan, or the whole default list when the scan has none. */
	public Theme orDefault(String key) {
		return find(key).orElseGet(() -> new Theme(lists.get(DEFAULT_LIST), null));
	}

	/** The classes kept on a finding, as a set. */
	public static Set<String> classes(String stored) {
		return stored == null || stored.isBlank() ? Set.of()
				: Arrays.stream(stored.strip().split("\\s+")).collect(Collectors.toUnmodifiableSet());
	}

	private static ThemeList read(JsonNode node) {
		String id = node.path("id").asString("");
		if (!ID.matcher(id).matches()) {
			throw new IllegalStateException("A theme list has no valid id: " + id);
		}
		List<Item> items = new ArrayList<>();
		for (JsonNode item : node.path("items")) {
			String itemId = item.path("id").asString("");
			if (!ITEM_ID.matcher(itemId).matches()) {
				throw new IllegalStateException("An item of " + id + " has no valid id: " + itemId);
			}
			Set<String> match = new java.util.LinkedHashSet<>();
			item.path("match").forEach((value) -> match.add(value.asString("")));
			List<String> checklist = new ArrayList<>();
			item.path("checklist").forEach((value) -> checklist.add(value.asString("")));
			items.add(new Item(itemId, item.path("title").asString(itemId), Set.copyOf(match), List.copyOf(checklist)));
		}
		if (items.isEmpty()) {
			throw new IllegalStateException("The theme list " + id + " has no items");
		}
		return new ThemeList(id, node.path("title").asString(id), node.path("edition").asString(""),
				node.path("source").asString(""), List.copyOf(items));
	}
}
