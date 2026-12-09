package io.github.ncibioussama.triagewarden.gitsource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;

/** The zip from a Git host becomes the code the scanners get (no Spring, no database). */
class RepositoryArchiveTests {

	@Test
	void keepsTheCodeWithoutTheTopFolder() throws IOException {
		byte[] zip = zip("repo-main-1a2b/", null, "repo-main-1a2b/src/App.java", "class App {}".getBytes(),
				"repo-main-1a2b/Dockerfile", "FROM alpine".getBytes(), "repo-main-1a2b/package-lock.json",
				"{}".getBytes());

		RepositoryArchive.Code code = RepositoryArchive.codeOnly(new ByteArrayInputStream(zip));

		assertThat(names(code.zip())).containsExactly("src/App.java", "Dockerfile", "package-lock.json");
		assertThat(code.files()).isEqualTo(3);
		assertThat(code.skipped()).isZero();
	}

	@Test
	void leavesOutWhatNoScannerReads() throws IOException {
		byte[] zip = zip("r/src/App.java", "class App {}".getBytes(), "r/img/Logo.PNG", new byte[] { 1, 2 },
				"r/docs/report.pdf", new byte[] { 3 }, "r/fonts/a.woff2", new byte[] { 4 }, "r/docs/report.tex",
				"\\section{x}".getBytes(), "r/.env.example", "A=1".getBytes());

		RepositoryArchive.Code code = RepositoryArchive.codeOnly(new ByteArrayInputStream(zip));

		// Text files stay, whatever their name: a scanner may read them.
		assertThat(names(code.zip())).containsExactly("src/App.java", "docs/report.tex", ".env.example");
		assertThat(code.skipped()).isEqualTo(3);
	}

	/**
	 * The case that failed on a real repository: large pictures next to a
	 * little code. Pictures no longer count against the code limit.
	 */
	@Test
	void largePicturesDoNotStopTheScan() throws IOException {
		byte[] picture = new byte[4 * 1024 * 1024];
		new Random(1).nextBytes(picture);
		List<Object> entries = new ArrayList<>(List.of("r/src/App.java", "class App {}".getBytes()));
		for (int i = 0; i < 20; i++) {
			entries.add("r/img/photo" + i + ".jpg");
			entries.add(picture);
		}

		RepositoryArchive.Code code = RepositoryArchive.codeOnly(new ByteArrayInputStream(zip(entries.toArray())));

		assertThat(names(code.zip())).containsExactly("src/App.java");
		assertThat(code.skipped()).isEqualTo(20);
		assertThat(code.zip().length).isLessThan(10_000);
	}

	@Test
	void tooMuchCodeIsRefused() {
		// Zeros compress to almost nothing: a small download that unpacks to more than the limit.
		InputStream bomb = new ByteArrayInputStream(bigZeros());

		assertThatThrownBy(() -> RepositoryArchive.codeOnly(bomb)).isInstanceOf(GitException.class)
			.satisfies((ex) -> assertThat(((GitException) ex).code()).isEqualTo("repository_too_large"));
	}

	@Test
	void anythingButAZipIsUnreadableOrEmpty() {
		RepositoryArchive.Code code = RepositoryArchive
			.codeOnly(new ByteArrayInputStream("not a zip".getBytes(StandardCharsets.UTF_8)));

		// No entry at all: the scan refuses it as an empty repository.
		assertThat(code.files()).isZero();
	}

	@Test
	void onlyTheFileExtensionDecides() {
		assertThat(RepositoryArchive.skipped("img/a.png")).isTrue();
		assertThat(RepositoryArchive.skipped("img/a.png.java")).isFalse();
		assertThat(RepositoryArchive.skipped("png/App.java")).isFalse();
		assertThat(RepositoryArchive.skipped(".png")).isFalse();
		assertThat(RepositoryArchive.skipped("Makefile")).isFalse();
	}

	private static byte[] bigZeros() {
		try {
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
				zip.putNextEntry(new ZipEntry("r/huge.txt"));
				byte[] zeros = new byte[1024 * 1024];
				for (long written = 0; written <= RepositoryArchive.MAX_CODE_BYTES; written += zeros.length) {
					zip.write(zeros);
				}
				zip.closeEntry();
			}
			return bytes.toByteArray();
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** Pairs of name and content; a null content makes a folder. */
	private static byte[] zip(Object... entries) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
			for (int i = 0; i < entries.length; i += 2) {
				zip.putNextEntry(new ZipEntry((String) entries[i]));
				if (entries[i + 1] != null) {
					zip.write((byte[]) entries[i + 1]);
				}
				zip.closeEntry();
			}
		}
		return bytes.toByteArray();
	}

	private static List<String> names(byte[] zip) throws IOException {
		List<String> names = new ArrayList<>();
		try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
			ZipEntry entry;
			while ((entry = in.getNextEntry()) != null) {
				names.add(entry.getName());
			}
		}
		return names;
	}
}
