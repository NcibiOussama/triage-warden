package io.github.ncibioussama.triagewarden.finding;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;

import org.springframework.stereotype.Component;

/**
 * Reads the zip of source code that can come with a report, and keeps the
 * files that the findings point to.
 *
 * A zip from outside is dangerous in three known ways, and each is handled:
 *
 * - "zip slip": an entry named "../../etc/x" that escapes the folder when the
 *   archive is extracted. Nothing is extracted here: entries are read in
 *   memory and their names are only compared with the paths of the findings.
 * - "zip bomb": a small archive that expands to gigabytes. The bytes are
 *   counted while they are read, and the import stops over a limit.
 * - too many entries: the import stops over a limit.
 */
@Component
class SourceArchive {

	static final int MAX_ENTRIES = 20_000;

	static final long MAX_TOTAL_BYTES = 300L * 1024 * 1024;

	/** A bigger file is skipped: it is not something a model should read. */
	static final int MAX_FILE_BYTES = 500_000;

	private final int maxEntries;

	private final long maxTotalBytes;

	private final int maxFileBytes;

	SourceArchive() {
		this(MAX_ENTRIES, MAX_TOTAL_BYTES, MAX_FILE_BYTES);
	}

	SourceArchive(int maxEntries, long maxTotalBytes, int maxFileBytes) {
		this.maxEntries = maxEntries;
		this.maxTotalBytes = maxTotalBytes;
		this.maxFileBytes = maxFileBytes;
	}

	/**
	 * @param wantedPaths the file paths of the findings, as written in the report
	 * @return the content of the wanted files that were found, by wanted path
	 */
	Map<String, String> read(InputStream zip, Set<String> wantedPaths) {
		return read(zip, wantedPaths, null);
	}

	/**
	 * @param routes when not null, every other code file is offered to it
	 * (roadmap B8b); the files that declare routes are kept too, under their
	 * name in the archive
	 * @return the content of the wanted files that were found, by wanted
	 * path, and of the files with routes
	 */
	Map<String, String> read(InputStream zip, Set<String> wantedPaths, RouteIndex routes) {
		Map<String, String> found = new LinkedHashMap<>();
		byte[] buffer = new byte[8192];
		long totalBytes = 0;
		int entries = 0;
		try (ZipInputStream archive = new ZipInputStream(zip, StandardCharsets.UTF_8)) {
			ZipEntry entry;
			while ((entry = archive.getNextEntry()) != null) {
				if (++entries > maxEntries) {
					throw FindingException.invalid("source_too_large");
				}
				String wanted = entry.isDirectory() ? null : match(entry.getName(), wantedPaths, found);
				String routeFile = wanted == null && !entry.isDirectory() && routes != null
						&& routes.wants(normalize(entry.getName())) ? normalize(entry.getName()) : null;
				ByteArrayOutputStream content = wanted == null && routeFile == null ? null
						: new ByteArrayOutputStream();
				int read;
				while ((read = archive.read(buffer)) != -1) {
					totalBytes += read;
					if (totalBytes > maxTotalBytes) {
						throw FindingException.invalid("source_too_large");
					}
					if (content != null) {
						if (content.size() + read > maxFileBytes) {
							content = null;
						}
						else {
							content.write(buffer, 0, read);
						}
					}
				}
				if (content != null) {
					String text = content.toString(StandardCharsets.UTF_8);
					// A NUL character means a binary file, not source code.
					if (text.indexOf('\0') == -1) {
						if (wanted != null) {
							found.put(wanted, text);
						}
						else if (routes.offer(routeFile, text)) {
							found.putIfAbsent(routeFile, text);
						}
					}
				}
			}
		}
		catch (ZipException | IllegalArgumentException ex) {
			throw FindingException.invalid("not_a_zip");
		}
		catch (IOException ex) {
			throw FindingException.invalid("not_a_zip");
		}
		if (entries == 0) {
			throw FindingException.invalid("not_a_zip");
		}
		return found;
	}

	/**
	 * The wanted path that this entry is, or null. An entry "project/src/A.java"
	 * is the file of a finding in "src/A.java": archives often have one more
	 * folder at the top than the report. The first match of a path wins.
	 */
	private static String match(String entryName, Set<String> wantedPaths, Map<String, String> found) {
		String name = normalize(entryName);
		for (String wanted : wantedPaths) {
			if (found.containsKey(wanted)) {
				continue;
			}
			String path = normalize(wanted);
			if (!path.isEmpty() && (name.equals(path) || name.endsWith("/" + path))) {
				return wanted;
			}
		}
		return null;
	}

	private static String normalize(String path) {
		String normalized = path.replace('\\', '/');
		while (normalized.startsWith("./")) {
			normalized = normalized.substring(2);
		}
		while (normalized.startsWith("/")) {
			normalized = normalized.substring(1);
		}
		return normalized;
	}
}
