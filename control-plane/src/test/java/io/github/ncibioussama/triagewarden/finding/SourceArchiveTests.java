package io.github.ncibioussama.triagewarden.finding;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.github.ncibioussama.triagewarden.testsupport.Uploads;

class SourceArchiveTests {

	private final SourceArchive archive = new SourceArchive();

	private static ByteArrayInputStream zip(String... namesAndContents) {
		Map<String, String> entries = new LinkedHashMap<>();
		for (int i = 0; i < namesAndContents.length; i += 2) {
			entries.put(namesAndContents[i], namesAndContents[i + 1]);
		}
		return new ByteArrayInputStream(Uploads.zip(entries));
	}

	@Test
	void keepsOnlyTheFilesTheFindingsPointTo() {
		Map<String, String> found = archive.read(
				zip("src/A.java", "class A {}", "src/B.java", "class B {}", "README.md", "hello"),
				Set.of("src/A.java"));

		assertThat(found).containsExactly(Map.entry("src/A.java", "class A {}"));
	}

	@Test
	void findsAFileUnderAnExtraTopFolder() {
		Map<String, String> found = archive.read(zip("my-project-main/src/A.java", "class A {}"),
				Set.of("src/A.java", "./src/Missing.java"));

		assertThat(found).containsExactly(Map.entry("src/A.java", "class A {}"));
	}

	@Test
	void doesNotMatchAFileWhoseNameOnlyEndsTheSameWay() {
		Map<String, String> found = archive.read(zip("src/NotA.java", "class NotA {}"), Set.of("A.java"));

		assertThat(found).isEmpty();
	}

	@Test
	void neverUsesAnEntryNameAsAPath() {
		// "Zip slip": an entry that would escape the folder if it were extracted.
		Map<String, String> found = archive.read(
				zip("../../../../tmp/evil.sh", "rm -rf /", "..\\..\\windows\\evil.bat", "del", "src/A.java", "ok"),
				Set.of("src/A.java"));

		// Nothing is extracted, and the result is keyed by the path of the finding.
		assertThat(found).containsExactly(Map.entry("src/A.java", "ok"));
	}

	@Test
	void takesTheFirstFileWhenTwoMatch() {
		Map<String, String> found = archive.read(zip("one/src/A.java", "first", "two/src/A.java", "second"),
				Set.of("src/A.java"));

		assertThat(found).containsEntry("src/A.java", "first");
	}

	@Test
	void skipsAFileThatIsTooLargeOrBinary() {
		SourceArchive small = new SourceArchive(100, 10_000, 20);

		Map<String, String> found = small.read(
				zip("Big.java", "x".repeat(21), "Bin.java", "a\0b", "Ok.java", "x".repeat(20)),
				Set.of("Big.java", "Bin.java", "Ok.java"));

		assertThat(found).containsOnlyKeys("Ok.java");
	}

	@Test
	void stopsAnArchiveThatExpandsTooMuch() {
		// A "zip bomb" in small: 5,000 bytes of zeros compress to almost nothing.
		SourceArchive small = new SourceArchive(100, 4_000, 500);

		assertThatThrownBy(() -> small.read(zip("zeros.bin", "0".repeat(5_000)), Set.of("A.java")))
			.isInstanceOf(FindingException.class)
			.hasMessage("source_too_large");
	}

	@Test
	void stopsAnArchiveWithTooManyEntries() {
		SourceArchive small = new SourceArchive(2, 10_000, 500);

		assertThatThrownBy(() -> small.read(zip("a", "1", "b", "2", "c", "3"), Set.of("A.java")))
			.isInstanceOf(FindingException.class)
			.hasMessage("source_too_large");
	}

	@Test
	void refusesAFileThatIsNotAZip() {
		var notZip = new ByteArrayInputStream("this is not a zip".getBytes(StandardCharsets.UTF_8));

		assertThatThrownBy(() -> archive.read(notZip, Set.of("A.java"))).isInstanceOf(FindingException.class)
			.hasMessage("not_a_zip");
	}
}
