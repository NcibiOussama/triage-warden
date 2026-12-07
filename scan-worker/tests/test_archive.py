import io
import stat
import zipfile
from pathlib import Path

import pytest

from worker import archive


def make_zip(path: Path, entries: dict[str, bytes], links: dict[str, str] | None = None) -> Path:
    with zipfile.ZipFile(path, "w") as zf:
        for name, content in entries.items():
            zf.writestr(name, content)
        for name, target in (links or {}).items():
            info = zipfile.ZipInfo(name)
            info.external_attr = (stat.S_IFLNK | 0o777) << 16
            zf.writestr(info, target)
    return path


def test_unpacks_files_in_folders(tmp_path):
    zip_path = make_zip(tmp_path / "a.zip", {"src/App.java": b"class App {}", "README": b"hi"})
    target = tmp_path / "out"
    target.mkdir()

    result = archive.unpack(zip_path, target)

    assert result.files == 2
    assert (target / "src" / "App.java").read_bytes() == b"class App {}"


@pytest.mark.parametrize("name", ["../evil.txt", "a/../../evil.txt", "/etc/passwd", "C:/evil.txt"])
def test_refuses_a_path_that_leaves_the_folder(tmp_path, name):
    zip_path = make_zip(tmp_path / "a.zip", {name: b"x"})
    target = tmp_path / "out"
    target.mkdir()

    with pytest.raises(archive.ArchiveError) as refused:
        archive.unpack(zip_path, target)

    assert refused.value.code == "archive_invalid"
    assert not (tmp_path / "evil.txt").exists()


def test_skips_links(tmp_path):
    zip_path = make_zip(tmp_path / "a.zip", {"ok.txt": b"x"}, links={"link": "/etc/passwd"})
    target = tmp_path / "out"
    target.mkdir()

    result = archive.unpack(zip_path, target)

    assert result.skipped == 1
    assert not (target / "link").exists()


def test_refuses_too_many_entries(tmp_path, monkeypatch):
    monkeypatch.setattr(archive, "MAX_ENTRIES", 3)
    zip_path = make_zip(tmp_path / "a.zip", {f"f{i}": b"x" for i in range(4)})
    target = tmp_path / "out"
    target.mkdir()

    with pytest.raises(archive.ArchiveError) as refused:
        archive.unpack(zip_path, target)

    assert refused.value.code == "archive_too_large"


def test_stops_a_zip_bomb_by_the_bytes_really_written(tmp_path, monkeypatch):
    monkeypatch.setattr(archive, "MAX_TOTAL_BYTES", 100_000)
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        zf.writestr("a", b"0" * 60_000)
        zf.writestr("b", b"0" * 60_000)
    zip_path = tmp_path / "bomb.zip"
    zip_path.write_bytes(buffer.getvalue())
    target = tmp_path / "out"
    target.mkdir()

    with pytest.raises(archive.ArchiveError) as refused:
        archive.unpack(zip_path, target)

    assert refused.value.code == "archive_too_large"


def test_leaves_out_a_file_too_large_to_scan(tmp_path, monkeypatch):
    monkeypatch.setattr(archive, "MAX_FILE_BYTES", 10)
    zip_path = make_zip(tmp_path / "a.zip", {"big.bin": b"x" * 100, "small.txt": b"x"})
    target = tmp_path / "out"
    target.mkdir()

    result = archive.unpack(zip_path, target)

    assert result.files == 1
    assert result.skipped == 1
    assert not (target / "big.bin").exists()


def test_refuses_what_is_not_a_zip(tmp_path):
    not_zip = tmp_path / "a.zip"
    not_zip.write_bytes(b"just text")
    target = tmp_path / "out"
    target.mkdir()

    with pytest.raises(archive.ArchiveError) as refused:
        archive.unpack(not_zip, target)

    assert refused.value.code == "archive_invalid"
