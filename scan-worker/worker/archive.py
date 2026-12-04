"""Unpacks the client's zip safely.

The zip comes from outside and may be built to harm us: paths that leave the
folder ("../../etc/passwd"), links, millions of entries, or a few kilobytes
that grow to gigabytes (a "zip bomb"). Each case is refused or skipped here,
before any scanner reads a file.
"""

import stat
import zipfile
from dataclasses import dataclass
from pathlib import Path, PurePosixPath

MAX_ENTRIES = 20_000
MAX_TOTAL_BYTES = 300 * 1024 * 1024
MAX_FILE_BYTES = 20 * 1024 * 1024
CHUNK = 64 * 1024


class ArchiveError(Exception):
    """The archive is refused. ``code`` is what the control plane is told."""

    def __init__(self, code: str, detail: str) -> None:
        super().__init__(detail)
        self.code = code


@dataclass
class Unpacked:
    files: int
    total_bytes: int
    skipped: int


def safe_name(name: str) -> PurePosixPath | None:
    """The entry's path inside the target folder, or None for a folder entry.

    Raises ArchiveError for a path that would leave the folder.
    """
    cleaned = name.replace("\\", "/")
    if cleaned.endswith("/"):
        return None
    path = PurePosixPath(cleaned)
    if not path.parts:
        raise ArchiveError("archive_invalid", "empty path")
    # "/x" on Unix, "C:/x" on Windows.
    if path.is_absolute() or ":" in path.parts[0]:
        raise ArchiveError("archive_invalid", f"absolute path: {name!r}")
    if any(part == ".." for part in path.parts):
        raise ArchiveError("archive_invalid", f"path leaves the folder: {name!r}")
    if any(ord(c) < 32 for c in cleaned):
        raise ArchiveError("archive_invalid", "control character in a path")
    return path


def is_link(info: zipfile.ZipInfo) -> bool:
    """Links and other special files made on Unix carry their type in the upper bits."""
    file_type = stat.S_IFMT(info.external_attr >> 16)
    # 0: no type given (zips made on Windows, or by Python's writestr).
    return file_type not in (0, stat.S_IFREG, stat.S_IFDIR)


def unpack(zip_path: Path, target: Path) -> Unpacked:
    """Unpacks into ``target`` (which must exist and be empty)."""
    try:
        archive = zipfile.ZipFile(zip_path)
    except (zipfile.BadZipFile, OSError) as error:
        raise ArchiveError("archive_invalid", "not a zip") from error
    root = target.resolve()
    files = total = skipped = 0
    with archive:
        entries = archive.infolist()
        if len(entries) > MAX_ENTRIES:
            raise ArchiveError("archive_too_large", f"{len(entries)} entries")
        for info in entries:
            path = safe_name(info.filename)
            if path is None:
                continue
            if is_link(info) or info.flag_bits & 0x1:
                # A link could point outside; an encrypted entry cannot be read.
                skipped += 1
                continue
            destination = (root / path).resolve()
            if not destination.is_relative_to(root):
                raise ArchiveError("archive_invalid", f"path leaves the folder: {info.filename!r}")
            destination.parent.mkdir(parents=True, exist_ok=True)
            # Count the bytes really written: the sizes in the zip can lie.
            written = 0
            try:
                with archive.open(info) as source, open(destination, "xb") as out:
                    while chunk := source.read(CHUNK):
                        written += len(chunk)
                        total += len(chunk)
                        if written > MAX_FILE_BYTES:
                            break
                        if total > MAX_TOTAL_BYTES:
                            raise ArchiveError("archive_too_large", "more than 300 MB unpacked")
                        out.write(chunk)
            except FileExistsError:
                skipped += 1
                continue
            except (zipfile.BadZipFile, OSError, EOFError, NotImplementedError) as error:
                detail = f"unreadable entry: {info.filename!r}"
                raise ArchiveError("archive_invalid", detail) from error
            if written > MAX_FILE_BYTES:
                # Too large to scan usefully (generated or binary): leave it out.
                destination.unlink()
                skipped += 1
                continue
            files += 1
    return Unpacked(files=files, total_bytes=total, skipped=skipped)
