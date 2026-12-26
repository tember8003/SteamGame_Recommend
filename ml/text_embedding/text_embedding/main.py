import argparse
from dataclasses import dataclass
from datetime import datetime, timezone
import os
import sys
import time

DEFAULT_MODEL_ID = "BAAI/bge-m3"


@dataclass
class Config:
    limit: int = 3000
    chunk: int = 256
    model: str = "bge-m3"
    dry_run: bool = False


def run(store, encoder, config: Config, log=print, now=None) -> int:
    # dry_run 은 대상과 인코딩만 점검하고 DB 저장과 crawl_log 기록을 생략한다
    clock = now or (lambda: datetime.now(timezone.utc))
    log_id = None if config.dry_run else store.start_log()
    started = time.monotonic()
    processed = 0
    failed = 0

    try:
        targets = store.select_targets(config.limit)
        chunk_size = max(1, config.chunk)

        for offset in range(0, len(targets), chunk_size):
            batch_appids = targets[offset : offset + chunk_size]
            # 글을 읽기 전에 시각을 찍어야 인코딩 도중 바뀐 content_updated_at 을 다음 실행에서 다시 잡는다
            read_at = clock()
            docs_by_appid = store.load_docs(batch_appids)

            valid_appids: list[int] = []
            valid_docs: list[str] = []
            for appid in batch_appids:
                text = (docs_by_appid.get(appid) or "").strip()
                if not text:
                    failed += 1
                    continue
                valid_appids.append(appid)
                valid_docs.append(text)

            if valid_appids:
                vectors = encoder.encode(valid_docs)
                if not config.dry_run:
                    store.upsert(valid_appids, vectors, config.model, read_at)
                processed += len(valid_appids)

            log(
                f"chunk={offset // chunk_size + 1} processed={processed} failed={failed} "
                f"seconds={int(time.monotonic() - started)}"
            )

        remaining = store.count_remaining()
        note = (
            f"processed={processed} failed={failed} remaining={remaining} "
            f"seconds={int(time.monotonic() - started)}"
        )
        if config.dry_run:
            log(note + " dry-run, not written")
            return 0

        log(note)
        store.finish_log(log_id, processed, failed, note)
        return 0
    except Exception as e:
        if log_id is not None:
            # 대시보드와 디스코드 알림이 실패로 인식하도록 note 앞에 FAILED: 를 붙인다
            store.finish_log(
                log_id,
                processed,
                failed + 1,
                f"FAILED: error={type(e).__name__}: {e}"[:500],
            )
        raise


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description="게임 설명문 bge-m3 임베딩 배치")
    parser.add_argument("--limit", type=int, default=3000)
    parser.add_argument("--chunk", type=int, default=256)
    parser.add_argument("--device", choices=["cpu", "cuda"], default="cpu")
    parser.add_argument("--fp16", action="store_true")
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args(argv)

    import text_embedding.db as db
    import text_embedding.encoder as enc

    config = Config(limit=args.limit, chunk=args.chunk, model="bge-m3", dry_run=args.dry_run)
    # 도커 이미지 안에 내려받은 로컬 모델 경로가 있으면 허브 대신 그 경로를 직접 읽는다
    model_id = os.environ.get("TEXT_EMBEDDING_MODEL") or DEFAULT_MODEL_ID
    encoder = enc.Encoder(model_id, args.device, args.fp16)
    with db.connect() as conn:
        return run(db.Store(conn), encoder, config)


if __name__ == "__main__":
    sys.exit(main())
