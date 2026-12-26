from datetime import datetime, timedelta, timezone

import numpy as np
import pytest

from text_embedding.main import Config, main, run


class FakeStore:
    def __init__(self, targets, docs, remaining_after=0):
        self.targets = list(targets)
        self.docs = dict(docs)
        self.remaining_after = remaining_after
        self.logs = []
        self.finished = []
        self.upserts = []
        self.load_calls = []

    def select_targets(self, limit):
        return self.targets[:limit] if limit > 0 else list(self.targets)

    def load_docs(self, appids):
        self.load_calls.append((datetime.now(timezone.utc), list(appids)))
        return {appid: self.docs.get(appid, "") for appid in appids}

    def upsert(self, appids, vectors, model, read_at):
        self.upserts.append((list(appids), vectors, model, read_at))
        return len(appids)

    def count_remaining(self):
        return self.remaining_after

    def start_log(self):
        self.logs.append("started")
        return 7

    def finish_log(self, log_id, processed, failed, note):
        self.finished.append((log_id, processed, failed, note))


class FakeEncoder:
    def __init__(self, fail_on_call=None):
        self.calls = []
        self.fail_on_call = fail_on_call

    def encode(self, docs):
        self.calls.append(list(docs))
        if self.fail_on_call is not None and len(self.calls) == self.fail_on_call:
            raise RuntimeError("encoder boom")
        return np.ones((len(docs), 1024), dtype=np.float32)


def test_chunks_600_targets_into_three_upserts_and_logs_summary():
    targets = list(range(1, 601))
    docs = {appid: f"Game {appid}" for appid in targets}
    store = FakeStore(targets, docs, remaining_after=0)
    encoder = FakeEncoder()

    code = run(store, encoder, Config(limit=3000, chunk=256, model="bge-m3"))

    assert code == 0
    assert [len(batch[0]) for batch in store.upserts] == [256, 256, 88]
    assert all(batch[2] == "bge-m3" for batch in store.upserts)
    assert len(store.finished) == 1
    log_id, processed, failed, note = store.finished[0]
    assert (log_id, processed, failed) == (7, 600, 0)
    assert note.startswith("processed=600 failed=0 remaining=0")


def test_skips_empty_docs_without_calling_encoder_and_counts_as_failed():
    targets = [1, 2, 3]
    docs = {1: "Game 1", 2: "   ", 3: "Game 3"}
    store = FakeStore(targets, docs, remaining_after=1)
    encoder = FakeEncoder()

    code = run(store, encoder, Config(limit=10, chunk=256))

    assert code == 0
    assert encoder.calls == [["Game 1", "Game 3"]]
    assert [batch[0] for batch in store.upserts] == [[1, 3]]
    _, processed, failed, note = store.finished[0]
    assert (processed, failed) == (2, 1)
    assert note.startswith("processed=2 failed=1 remaining=1")


def test_zero_targets_exits_cleanly_with_processed_zero():
    store = FakeStore([], {}, remaining_after=0)
    encoder = FakeEncoder()

    code = run(store, encoder, Config(limit=3000, chunk=256))

    assert code == 0
    assert encoder.calls == []
    assert store.upserts == []
    _, processed, failed, note = store.finished[0]
    assert (processed, failed) == (0, 0)
    assert note.startswith("processed=0 failed=0 remaining=0")


def test_exception_on_second_chunk_keeps_first_chunk_and_records_failed_note():
    targets = list(range(1, 301))
    docs = {appid: f"Game {appid}" for appid in targets}
    store = FakeStore(targets, docs)
    encoder = FakeEncoder(fail_on_call=2)

    with pytest.raises(RuntimeError, match="encoder boom"):
        run(store, encoder, Config(limit=3000, chunk=256))

    # 첫 묶음 256건은 이미 저장되어 있어야 한다
    assert [len(batch[0]) for batch in store.upserts] == [256]
    assert len(store.finished) == 1
    _, processed, failed, note = store.finished[0]
    assert processed == 256
    assert failed >= 1
    assert note.startswith("FAILED:")
    assert "RuntimeError" in note


def test_dry_run_skips_start_log_and_upsert():
    targets = [1, 2, 3]
    docs = {1: "Game 1", 2: "Game 2", 3: "Game 3"}
    store = FakeStore(targets, docs)
    encoder = FakeEncoder()

    code = run(store, encoder, Config(limit=10, chunk=256, dry_run=True))

    assert code == 0
    assert store.logs == []
    assert store.upserts == []
    assert store.finished == []


def test_read_at_is_captured_before_load_docs():
    t0 = datetime(2026, 12, 26, 0, 0, 0, tzinfo=timezone.utc)
    ticks = iter([t0, t0 + timedelta(seconds=10)])
    events = []

    class TimedStore(FakeStore):
        def load_docs(self, appids):
            events.append(("load_docs", t0 + timedelta(seconds=1)))
            return super().load_docs(appids)

        def upsert(self, appids, vectors, model, read_at):
            events.append(("upsert", read_at))
            return super().upsert(appids, vectors, model, read_at)

    store = TimedStore([1], {1: "Game 1"})
    encoder = FakeEncoder()

    run(store, encoder, Config(limit=10, chunk=256), now=lambda: next(ticks))

    load_time = events[0][1]
    upsert_read_at = events[1][1]
    # 글을 읽기 전에 찍은 시각이어야 인코딩 도중 바뀐 content_updated_at 을 다음 실행에서 놓치지 않는다
    assert upsert_read_at < load_time


def test_main_parses_cli_options(monkeypatch):
    import text_embedding.db as db_mod
    import text_embedding.encoder as enc_mod
    import text_embedding.main as main_mod

    class Conn:
        def __enter__(self):
            return self

        def __exit__(self, *args):
            return False

    captured = {}

    def fake_encoder(model_id, device, fp16):
        captured["encoder"] = (model_id, device, fp16)
        return FakeEncoder()

    def fake_run(store, encoder, config):
        captured["config"] = config
        return 0

    monkeypatch.setattr(db_mod, "connect", lambda: Conn())
    monkeypatch.setattr(db_mod, "Store", lambda conn: "store")
    monkeypatch.setattr(enc_mod, "Encoder", fake_encoder)
    monkeypatch.setattr(main_mod, "run", fake_run)

    code = main(["--limit", "100", "--chunk", "64", "--device", "cuda", "--fp16", "--dry-run"])

    assert code == 0
    assert captured["encoder"] == ("BAAI/bge-m3", "cuda", True)
    assert captured["config"] == Config(limit=100, chunk=64, model="bge-m3", dry_run=True)


def test_main_uses_model_path_from_env_when_set(monkeypatch):
    import text_embedding.db as db_mod
    import text_embedding.encoder as enc_mod
    import text_embedding.main as main_mod

    class Conn:
        def __enter__(self):
            return self

        def __exit__(self, *args):
            return False

    seen_model = []

    def fake_encoder(model_id, device, fp16):
        seen_model.append(model_id)
        return FakeEncoder()

    monkeypatch.setenv("TEXT_EMBEDDING_MODEL", "/app/model")
    monkeypatch.setattr(db_mod, "connect", lambda: Conn())
    monkeypatch.setattr(db_mod, "Store", lambda conn: "store")
    monkeypatch.setattr(enc_mod, "Encoder", fake_encoder)
    monkeypatch.setattr(main_mod, "run", lambda store, encoder, config: 0)

    assert main([]) == 0
    assert seen_model == ["/app/model"]
