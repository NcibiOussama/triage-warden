package io.github.ncibioussama.triagewarden.gitsource;

import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.springframework.http.HttpStatus;

/**
 * Turns the zip a Git host sends into the zip the scanners get.
 *
 * <pre>
 * GitHub / GitLab zip ──► read as it downloads (never kept whole)
 *     "owner-repo-1a2b3c4/src/App.java"   ──► "src/App.java"   (kept)
 *     "owner-repo-1a2b3c4/img/logo.png"   ──► skipped: images, documents, media,
 *                                              fonts, archives and binaries
 *                                              are never read by the scanners
 * </pre>
 *
 * The first folder is named after the commit, so it changes with every commit;
 * dropped, the same file keeps the same path from scan to scan (B5).
 *
 * Real repositories carry pictures, PDFs and LaTeX next to the code, and those
 * are most of their size. Only the code is kept, so the limits count code:
 * the download itself may be large ({@link #MAX_DOWNLOAD_BYTES}), the code
 * kept may not ({@link #MAX_CODE_BYTES}). The zip comes from outside: it is
 * read entry by entry with limits on the number of entries and on every size.
 * The scan worker checks every path again before it writes anything.
 */
final class RepositoryArchive {

	/** The largest zip we accept from a Git host: images and documents included. */
	static final long MAX_DOWNLOAD_BYTES = 1024L * 1024 * 1024;

	/** Entries read in all, kept or not: a zip of millions of tiny entries stops here. */
	static final int MAX_ENTRIES_READ = 200_000;

	/** Code files kept. */
	static final int MAX_ENTRIES = 20_000;

	/** The code kept, unpacked. */
	static final long MAX_CODE_BYTES = 300L * 1024 * 1024;

	/**
	 * Files no scanner reads. A list of what to skip rather than of what to keep:
	 * scanners also read Dockerfiles, lock files and configs with any name.
	 */
	static final Set<String> SKIPPED = Set.of(
			// images
			"png", "jpg", "jpeg", "gif", "bmp", "ico", "icns", "webp", "tif", "tiff", "psd", "heic", "avif", "eps",
			// documents
			"pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "dvi",
			// fonts
			"ttf", "otf", "woff", "woff2", "eot",
			// audio and video
			"mp3", "mp4", "wav", "ogg", "flac", "m4a", "avi", "mov", "mkv", "webm",
			// archives
			"zip", "tar", "gz", "tgz", "bz2", "xz", "7z", "rar",
			// binaries and data
			"exe", "dll", "so", "dylib", "bin", "o", "a", "class", "pyc", "iso", "dmg", "sqlite", "db",
			// model weights
			"pt", "pth", "onnx", "h5", "safetensors", "ckpt", "npy", "npz", "parquet");

	/** What was kept and what was skipped. */
	record Code(byte[] zip, int files, int skipped) {
	}

	private RepositoryArchive() {
	}

	/** Reads a download from a Git host, as it arrives, and keeps the code. */
	static Code codeOnly(InputStream download) {
		ByteArrayOutputStream copy = new ByteArrayOutputStream();
		int read = 0;
		int files = 0;
		int skipped = 0;
		long code = 0;
		try (ZipInputStream in = new ZipInputStream(new Limited(download, MAX_DOWNLOAD_BYTES));
				ZipOutputStream out = new ZipOutputStream(copy)) {
			byte[] buffer = new byte[64 * 1024];
			ZipEntry entry;
			while ((entry = in.getNextEntry()) != null) {
				if (++read > MAX_ENTRIES_READ) {
					throw tooLarge();
				}
				String name = entry.getName().replace('\\', '/');
				int slash = name.indexOf('/');
				String inside = slash < 0 ? "" : name.substring(slash + 1);
				if (inside.isEmpty() || entry.isDirectory()) {
					// The top folder itself, or a folder: the worker makes folders as needed.
					continue;
				}
				if (skipped(inside)) {
					skipped++;
					continue;
				}
				if (++files > MAX_ENTRIES) {
					throw tooLarge();
				}
				out.putNextEntry(new ZipEntry(inside));
				int n;
				while ((n = in.read(buffer)) != -1) {
					code += n;
					if (code > MAX_CODE_BYTES) {
						throw tooLarge();
					}
					out.write(buffer, 0, n);
				}
				out.closeEntry();
			}
		}
		catch (IOException | IllegalArgumentException ex) {
			throw new GitException(HttpStatus.BAD_GATEWAY, "repository_unreadable");
		}
		return new Code(copy.toByteArray(), files, skipped);
	}

	static boolean skipped(String path) {
		String file = path.substring(path.lastIndexOf('/') + 1);
		int dot = file.lastIndexOf('.');
		return dot > 0 && SKIPPED.contains(file.substring(dot + 1).toLowerCase(Locale.ROOT));
	}

	private static GitException tooLarge() {
		return new GitException(HttpStatus.CONTENT_TOO_LARGE, "repository_too_large");
	}

	/** Stops a download past a number of bytes, whatever the zip says about itself. */
	private static final class Limited extends FilterInputStream {

		private final long max;

		private long count;

		Limited(InputStream in, long max) {
			super(in);
			this.max = max;
		}

		@Override
		public int read() throws IOException {
			int b = super.read();
			if (b != -1) {
				count(1);
			}
			return b;
		}

		@Override
		public int read(byte[] b, int off, int len) throws IOException {
			int n = super.read(b, off, len);
			if (n > 0) {
				count(n);
			}
			return n;
		}

		@Override
		public long skip(long n) throws IOException {
			long skippedBytes = super.skip(n);
			count(skippedBytes);
			return skippedBytes;
		}

		private void count(long n) {
			count += n;
			if (count > max) {
				throw tooLarge();
			}
		}
	}
}
