package io.github.ncibioussama.triagewarden.finding;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The routes of an uploaded project: which method of the code answers which
 * URL (roadmap B8b). A DAST alert has a URL and no line of code; with this
 * index it points to the method that handles that URL, and the agent reads
 * that code.
 *
 * <pre>
 * source files ── offer() ──► routes: GET /api/products/{*}  ProductController.java:42-58
 * alert "GET https://shop/app/api/products/12" ── match() ──► ProductController.java:42-58
 * </pre>
 *
 * It reads the code as text with patterns, for the usual ways to declare a
 * route: Spring and NestJS annotations, Express calls, Flask and FastAPI
 * decorators. It runs no code. A route mounted under a prefix in another file
 * (a context path, a router or blueprint prefix) is still found: a route may
 * match the end of the URL's path. When two different methods match equally
 * well, the alert gets none, rather than a guess.
 */
final class RouteIndex {

	/** At most this many routes are kept for one import. */
	static final int MAX_ROUTES = 5000;

	/** Source files the index reads; bigger projects keep the first ones. */
	static final long MAX_READ_CHARS = 30L * 1024 * 1024;

	private static final Set<String> EXTENSIONS = Set.of("java", "kt", "js", "mjs", "cjs", "ts", "py");

	private static final Pattern SKIPPED = Pattern.compile(
			"(?i)(^|/)(node_modules|test|tests|__tests__|target|build|dist|\\.git|venv|\\.venv)/|\\.(spec|test)\\.[a-z]+$");

	private static final Set<String> METHODS = Set.of("GET", "POST", "PUT", "DELETE", "PATCH");

	// Spring and NestJS: @GetMapping("/x"), @Get(':id'), @RequestMapping(value = "/x", method = RequestMethod.POST)
	private static final Pattern ANNOTATION = Pattern.compile(
			"^\\s*@((Get|Post|Put|Delete|Patch)(Mapping)?|RequestMapping)\\b\\s*(\\(.*)?$");

	// A path for the whole class. In Spring only @RequestMapping (the value of
	// @Controller there is a bean name); in NestJS, @Controller('users').
	private static final Pattern CLASS_PREFIX = Pattern.compile("^\\s*@(RequestMapping|Controller)\\s*(\\(.*)$");

	// The path argument: value = "/x", path = {"/x"}, or a string first in the brackets.
	private static final Pattern NAMED_PATH = Pattern.compile("\\b(value|path)\\s*=\\s*\\{?\\s*\"([^\"]*)\"");

	private static final Pattern FIRST_PATH = Pattern.compile("^\\(\\s*\\{?\\s*[\"'`]([^\"'`]*)[\"'`]");

	private static final Pattern CLASS = Pattern.compile(
			"^\\s*(export\\s+)?(public\\s+|abstract\\s+|final\\s+|open\\s+|data\\s+)*(class|interface|object)\\s");

	private static final Pattern STRING = Pattern.compile("[\"'`]([^\"'`]*)[\"'`]");

	private static final Pattern REQUEST_METHOD = Pattern.compile("RequestMethod\\.(GET|POST|PUT|DELETE|PATCH)");

	// Express: app.get('/x', ...), router.post("/x", ...)
	private static final Pattern EXPRESS = Pattern.compile(
			"\\b[A-Za-z_$][\\w$]*\\.(get|post|put|delete|patch|all)\\(\\s*[\"'`](/[^\"'`]*)[\"'`]\\s*,");

	// Flask and FastAPI: @app.route("/x", methods=["POST"]), @router.get("/x")
	private static final Pattern PYTHON = Pattern.compile(
			"^\\s*@[A-Za-z_][\\w.]*\\.(route|get|post|put|delete|patch|api_route)\\(\\s*[rf]?[\"']([^\"']*)[\"'](.*)$");

	private static final Pattern PYTHON_DEF = Pattern.compile("^(\\s*)(async\\s+)?def\\s");

	private final List<Route> routes = new ArrayList<>();

	private long read;

	/** A route: the methods it answers (empty: all), its path, and where its handler is. */
	record Route(Set<String> methods, List<String> segments, String file, int startLine, int endLine) {
	}

	/** Whether the index wants to read this file of the archive. */
	boolean wants(String name) {
		String path = name.replace('\\', '/');
		int dot = path.lastIndexOf('.');
		return dot > 0 && EXTENSIONS.contains(path.substring(dot + 1).toLowerCase(Locale.ROOT))
				&& !SKIPPED.matcher(path).find() && read < MAX_READ_CHARS && routes.size() < MAX_ROUTES;
	}

	/**
	 * Reads the routes of one file.
	 *
	 * @return whether it declares any: then its content is worth keeping
	 */
	boolean offer(String name, String content) {
		if (!wants(name)) {
			return false;
		}
		read += content.length();
		int before = routes.size();
		String[] lines = content.split("\\R", -1);
		if (name.endsWith(".py")) {
			python(name, lines);
		}
		else {
			annotations(name, lines);
			express(name, lines);
		}
		return routes.size() > before;
	}

	int size() {
		return routes.size();
	}

	/**
	 * The handler of a request, or empty when none is found or two different
	 * handlers match equally well.
	 */
	Optional<Route> match(String method, String url) {
		List<String> path = segments(pathOf(url));
		Route best = null;
		int bestScore = -1;
		boolean tie = false;
		for (Route route : routes) {
			if (method != null && !route.methods().isEmpty() && !route.methods().contains(method)) {
				continue;
			}
			int score = score(route.segments(), path);
			if (score < 0) {
				continue;
			}
			// A route for this method beats one for every method.
			score = score * 2 + (route.methods().isEmpty() ? 0 : 1);
			if (score > bestScore) {
				best = route;
				bestScore = score;
				tie = false;
			}
			else if (score == bestScore && !sameHandler(best, route)) {
				tie = true;
			}
		}
		return tie ? Optional.empty() : Optional.ofNullable(best);
	}

	/**
	 * How well a route fits a path, or -1. The whole path is better than its
	 * end (the start may be a prefix declared elsewhere); a fixed segment is
	 * better than a parameter.
	 */
	private static int score(List<String> route, List<String> path) {
		if (route.size() > path.size() || (route.isEmpty() && !path.isEmpty())) {
			return -1;
		}
		int offset = path.size() - route.size();
		int fixed = 0;
		for (int i = 0; i < route.size(); i++) {
			String segment = route.get(i);
			if (segment.equals("*")) {
				continue;
			}
			if (!segment.equalsIgnoreCase(path.get(offset + i))) {
				return -1;
			}
			fixed++;
		}
		if (offset > 0 && fixed == 0) {
			// "/{id}" at the end of any path says nothing.
			return -1;
		}
		return (offset == 0 ? 10_000 : 0) + route.size() * 100 + fixed;
	}

	private static boolean sameHandler(Route a, Route b) {
		return a != null && a.file().equals(b.file()) && a.startLine() == b.startLine();
	}

	// ----- Spring and NestJS

	private void annotations(String file, String[] lines) {
		List<String> prefix = List.of();
		for (int i = 0; i < lines.length; i++) {
			Matcher classPrefix = CLASS_PREFIX.matcher(lines[i]);
			if (classPrefix.find() && nextIsClass(lines, i)
					&& (classPrefix.group(1).equals("RequestMapping") || file.endsWith(".ts"))) {
				prefix = segments(pathArgument(arguments(classPrefix.group(2), lines, i)));
				continue;
			}
			Matcher annotation = ANNOTATION.matcher(lines[i]);
			if (!annotation.find() || nextIsClass(lines, i)) {
				continue;
			}
			String kind = annotation.group(2) == null ? "REQUEST" : annotation.group(2).toUpperCase(Locale.ROOT);
			String arguments = arguments(annotation.group(4), lines, i);
			Set<String> methods;
			if (kind.equals("REQUEST")) {
				methods = new java.util.TreeSet<>();
				Matcher method = REQUEST_METHOD.matcher(arguments);
				while (method.find()) {
					methods.add(method.group(1));
				}
			}
			else {
				methods = Set.of(kind);
			}
			int handler = handlerLine(lines, i);
			if (handler < 0) {
				continue;
			}
			List<String> path = new ArrayList<>(prefix);
			path.addAll(segments(pathArgument(arguments)));
			add(new Route(methods, path, file, handler + 1, blockEnd(lines, handler) + 1));
		}
	}

	/** Whether a class (not a method) follows the annotations from line i. */
	private static boolean nextIsClass(String[] lines, int i) {
		for (int j = i + 1; j < Math.min(lines.length, i + 8); j++) {
			String line = lines[j].strip();
			if (line.isEmpty() || line.startsWith("@") || line.startsWith("//") || line.startsWith("*")
					|| line.startsWith(")") || line.startsWith("\"")) {
				continue;
			}
			return CLASS.matcher(lines[j]).find();
		}
		return false;
	}

	/** The line of the method after the annotations at line i, or -1. */
	private static int handlerLine(String[] lines, int i) {
		for (int j = i + 1; j < Math.min(lines.length, i + 12); j++) {
			String line = lines[j].strip();
			if (line.isEmpty() || line.startsWith("@") || line.startsWith("//") || line.startsWith(")")
					|| line.startsWith("\"") || line.startsWith("'")) {
				continue;
			}
			return line.contains("(") ? j : -1;
		}
		return -1;
	}

	// ----- Express

	private void express(String file, String[] lines) {
		for (int i = 0; i < lines.length; i++) {
			Matcher call = EXPRESS.matcher(lines[i]);
			if (call.find()) {
				String method = call.group(1).toUpperCase(Locale.ROOT);
				add(new Route(method.equals("ALL") ? Set.of() : Set.of(method), segments(call.group(2)), file, i + 1,
						blockEnd(lines, i) + 1));
			}
		}
	}

	// ----- Flask and FastAPI

	private void python(String file, String[] lines) {
		for (int i = 0; i < lines.length; i++) {
			Matcher decorator = PYTHON.matcher(lines[i]);
			if (!decorator.find()) {
				continue;
			}
			String kind = decorator.group(1).toUpperCase(Locale.ROOT);
			Set<String> methods;
			if (kind.equals("ROUTE") || kind.equals("API_ROUTE")) {
				String rest = joined(lines, i);
				methods = new java.util.TreeSet<>();
				Matcher listed = Pattern.compile("methods\\s*=\\s*[\\[(]([^\\])]*)").matcher(rest);
				if (listed.find()) {
					Matcher name = STRING.matcher(listed.group(1));
					while (name.find()) {
						String value = name.group(1).toUpperCase(Locale.ROOT);
						if (METHODS.contains(value)) {
							methods.add(value);
						}
					}
				}
				if (methods.isEmpty() && kind.equals("ROUTE")) {
					methods.add("GET");
				}
			}
			else {
				methods = Set.of(kind);
			}
			for (int j = i + 1; j < Math.min(lines.length, i + 15); j++) {
				Matcher def = PYTHON_DEF.matcher(lines[j]);
				if (def.find()) {
					add(new Route(methods, segments(decorator.group(2)), file, j + 1,
							indentEnd(lines, j, def.group(1).length()) + 1));
					break;
				}
			}
		}
	}

	/** The last line of a Python function that starts at line `start` with this indentation. */
	private static int indentEnd(String[] lines, int start, int indent) {
		int last = start;
		for (int j = start + 1; j < lines.length && j < start + 400; j++) {
			String line = lines[j];
			if (line.isBlank()) {
				continue;
			}
			int own = line.length() - line.stripLeading().length();
			if (own <= indent) {
				break;
			}
			last = j;
		}
		return last;
	}

	// ----- shared

	/** The last line of the block that opens at or after line `start`, by counting braces. */
	private static int blockEnd(String[] lines, int start) {
		int depth = 0;
		boolean opened = false;
		for (int j = start; j < lines.length && j < start + 400; j++) {
			for (char c : lines[j].toCharArray()) {
				if (c == '{') {
					depth++;
					opened = true;
				}
				else if (c == '}') {
					depth--;
				}
			}
			if (opened && depth <= 0) {
				return j;
			}
			if (!opened && j >= start + 2) {
				// No body here (a handler defined elsewhere): only this line.
				return start;
			}
		}
		return start;
	}

	/** Line i and the next lines, for an annotation written over several lines. */
	private static String joined(String[] lines, int i) {
		StringBuilder text = new StringBuilder();
		for (int j = i; j < Math.min(lines.length, i + 6); j++) {
			text.append(lines[j]).append(' ');
			if (lines[j].contains(")")) {
				break;
			}
		}
		return text.toString();
	}

	/**
	 * The brackets of an annotation that starts on line i. They go on to the
	 * next lines only when they do not close on this one, so the method below
	 * (with its own annotations) is not read as part of them.
	 */
	private static String arguments(String start, String[] lines, int i) {
		if (start == null) {
			return "";
		}
		return start.contains(")") ? start : start + " " + joined(lines, i + 1);
	}

	/** The path in the brackets of an annotation, such as ("/x") or (value = "/x"); "" when none. */
	private static String pathArgument(String arguments) {
		Matcher named = NAMED_PATH.matcher(arguments);
		if (named.find()) {
			return named.group(2);
		}
		Matcher first = FIRST_PATH.matcher(arguments.strip());
		return first.find() ? first.group(1) : "";
	}

	private void add(Route route) {
		if (routes.size() < MAX_ROUTES) {
			routes.add(route);
		}
	}

	/** "/api/{id}", "/api/:id", "/api/<int:id>" → ["api", "*"]. */
	static List<String> segments(String path) {
		List<String> segments = new ArrayList<>();
		if (path == null) {
			return segments;
		}
		for (String segment : path.split("/")) {
			if (segment.isBlank()) {
				continue;
			}
			boolean parameter = segment.startsWith("{") || segment.startsWith(":") || segment.startsWith("<")
					|| segment.startsWith("$") || segment.equals("*") || segment.equals("**");
			segments.add(parameter ? "*" : segment);
		}
		return segments;
	}

	/** The path of a URL, without host, query or fragment. */
	static String pathOf(String url) {
		if (url == null) {
			return "";
		}
		String path = url;
		int scheme = path.indexOf("://");
		if (scheme >= 0) {
			int slash = path.indexOf('/', scheme + 3);
			path = slash < 0 ? "/" : path.substring(slash);
		}
		for (char stop : new char[] { '?', '#', ';' }) {
			int at = path.indexOf(stop);
			if (at >= 0) {
				path = path.substring(0, at);
			}
		}
		return path;
	}
}
