package io.github.ncibioussama.triagewarden.gitsource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.springframework.http.HttpStatus;

/**
 * GitHub puts the whole repository in one folder named after the commit
 * ("owner-repo-1a2b3c4/src/App.java"). That name changes with every commit,
 * so the same file would get a new path in each scan and B5 could not
 * recognise its findings. This copy of the zip drops that first folder.
 *
 * The zip comes from outside: it is read entry by entry with limits on the
 * number of entries and on the unpacked size. The scan worker checks every
 * path again before it writes anything.
 */
final class RepositoryArchive {

	static final int MAX_ENTRIES = 20_000;

	static final long MAX_UNPACKED_BYTES = 300L * 1024 * 1024;

	private RepositoryArchive() {
	}

	static byte[] withoutTopFolder(byte[] zip) {
		ByteArrayOutputStream copy = new ByteArrayOutputStream(zip.length);
		int entries = 0;
		long unpacked = 0;
		try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip));
				ZipOutputStream out = new ZipOutputStream(copy)) {
			byte[] buffer = new byte[64 * 1024];
			ZipEntry entry;
			while ((entry = in.getNextEntry()) != null) {
				if (++entries > MAX_ENTRIES) {
					throw new GitException(HttpStatus.CONTENT_TOO_LARGE, "repository_too_large");
				}
				String name = entry.getName().replace('\\', '/');
				int slash = name.indexOf('/');
				String inside = slash < 0 ? "" : name.substring(slash + 1);
				if (inside.isEmpty() || entry.isDirectory()) {
					// The top folder itself, or a folder: the worker makes folders as needed.
					continue;
				}
				out.putNextEntry(new ZipEntry(inside));
				int read;
				while ((read = in.read(buffer)) != -1) {
					unpacked += read;
					if (unpacked > MAX_UNPACKED_BYTES) {
						throw new GitException(HttpStatus.CONTENT_TOO_LARGE, "repository_too_large");
					}
					out.write(buffer, 0, read);
				}
				out.closeEntry();
			}
		}
		catch (IOException | IllegalArgumentException ex) {
			throw new GitException(HttpStatus.BAD_GATEWAY, "repository_unreadable");
		}
		return copy.toByteArray();
	}
}
