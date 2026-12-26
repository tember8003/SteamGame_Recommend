import gzip

from text_embedding.export import EXPORT_SQL, export_to_gzip


def test_export_to_gzip_writes_copy_stream(tmp_path):
    chunks = [b"10\t[0.1,0.2]\tbge-m3\t2026-12-26T00:00:00Z\n", b"20\t[0.3,0.4]\tbge-m3\t2026-12-26T00:00:00Z\n"]
    seen_sql = []

    class FakeCopy:
        def __enter__(self):
            return iter(chunks)

        def __exit__(self, *args):
            return False

    class FakeCursor:
        def __enter__(self):
            return self

        def __exit__(self, *args):
            return False

        def copy(self, sql):
            seen_sql.append(sql)
            return FakeCopy()

    class FakeConn:
        def cursor(self):
            return FakeCursor()

    out_file = tmp_path / "out.copy.gz"
    written = export_to_gzip(FakeConn(), str(out_file))

    assert seen_sql == [EXPORT_SQL]
    assert written == sum(len(c) for c in chunks)
    with gzip.open(out_file, "rb") as f:
        assert f.read() == b"".join(chunks)
