from collections import defaultdict
from datetime import datetime
import os

import numpy as np
import psycopg

from text_embedding.doc import build_doc

# 리뷰 3개 이상 게임 가운데 비게임이 아니고 벡터가 없거나 내용이 바뀐 게임만 리뷰 많은 순으로 고른다
SELECT_TARGETS_SQL = (
    "SELECT g.appid "
    "FROM games g "
    "LEFT JOIN game_text_embeddings te ON te.appid = g.appid "
    "WHERE NOT g.non_game "
    "AND g.review_count >= 3 "
    "AND (te.appid IS NULL OR g.content_updated_at > te.embedded_at) "
    "ORDER BY g.review_count DESC NULLS LAST, g.appid ASC"
)

# cur.execute 내부에서 SQL 문자열을 이어 붙이지 않기 위해 LIMIT 포함 쿼리를 별도 상수로 둔다
SELECT_TARGETS_LIMITED_SQL = (
    "SELECT g.appid "
    "FROM games g "
    "LEFT JOIN game_text_embeddings te ON te.appid = g.appid "
    "WHERE NOT g.non_game "
    "AND g.review_count >= 3 "
    "AND (te.appid IS NULL OR g.content_updated_at > te.embedded_at) "
    "ORDER BY g.review_count DESC NULLS LAST, g.appid ASC "
    "LIMIT %s"
)

COUNT_REMAINING_SQL = (
    "SELECT COUNT(*) "
    "FROM games g "
    "LEFT JOIN game_text_embeddings te ON te.appid = g.appid "
    "WHERE NOT g.non_game "
    "AND g.review_count >= 3 "
    "AND (te.appid IS NULL OR g.content_updated_at > te.embedded_at)"
)

LOAD_GAMES_SQL = (
    "SELECT g.appid, g.name, g.genres, g.description "
    "FROM games g "
    "WHERE g.appid = ANY(%s)"
)

LOAD_TAGS_SQL = (
    "SELECT g.appid, t.name "
    "FROM games g "
    "JOIN game_tags gt ON gt.game_id = g.id "
    "JOIN tags t ON t.id = gt.tag_id "
    "WHERE g.appid = ANY(%s) "
    "ORDER BY g.appid, t.name"
)


def connect() -> psycopg.Connection:
    # 앱과 같은 .env 를 쓰고 호스트와 포트는 compose 가 준다
    return psycopg.connect(
        host=os.environ["DB_HOST"],
        port=os.environ.get("DB_PORT", "5432"),
        dbname=os.environ["DB_NAME"],
        user=os.environ["DB_USER"],
        password=os.environ["DB_PASSWORD"],
        autocommit=True,
    )


def to_vector_literal(v: np.ndarray) -> str:
    return "[" + ",".join(f"{float(x):.6f}" for x in v) + "]"


class Store:
    def __init__(self, conn: psycopg.Connection):
        self.conn = conn

    def select_targets(self, limit: int) -> list[int]:
        with self.conn.cursor() as cur:
            if limit > 0:
                cur.execute(SELECT_TARGETS_LIMITED_SQL, (limit,))
            else:
                cur.execute(SELECT_TARGETS_SQL)
            return [int(row[0]) for row in cur.fetchall()]

    def load_docs(self, appids: list[int]) -> dict[int, str]:
        if not appids:
            return {}
        with self.conn.cursor() as cur:
            cur.execute(LOAD_GAMES_SQL, (appids,))
            games = cur.fetchall()
            cur.execute(LOAD_TAGS_SQL, (appids,))
            tags_by_appid: dict[int, list[str]] = defaultdict(list)
            for appid, tag_name in cur.fetchall():
                tags_by_appid[int(appid)].append(tag_name)

        docs: dict[int, str] = {}
        for appid, name, genres, description in games:
            aid = int(appid)
            docs[aid] = build_doc(name, genres, tags_by_appid.get(aid, []), description)
        return docs

    def upsert(self, appids: list[int], vectors: np.ndarray, model: str, read_at: datetime) -> int:
        if not appids:
            return 0
        # 묶음마다 트랜잭션으로 커밋해 중간에 실패해도 앞선 묶음 결과는 남긴다
        with self.conn.transaction(), self.conn.cursor() as cur:
            cur.execute(
                "CREATE TEMP TABLE tmp_text_embedding (appid BIGINT PRIMARY KEY, vec TEXT) ON COMMIT DROP"
            )
            with cur.copy("COPY tmp_text_embedding (appid, vec) FROM STDIN") as copy:
                for appid, vector in zip(appids, vectors):
                    copy.write_row((int(appid), to_vector_literal(vector)))
            cur.execute(
                "INSERT INTO game_text_embeddings (appid, embedding, model, embedded_at) "
                "SELECT appid, vec::vector, %s, %s FROM tmp_text_embedding "
                "ON CONFLICT (appid) DO UPDATE "
                "SET embedding = EXCLUDED.embedding, "
                "model = EXCLUDED.model, "
                "embedded_at = EXCLUDED.embedded_at",
                (model, read_at),
            )
            return cur.rowcount

    def count_remaining(self) -> int:
        with self.conn.cursor() as cur:
            cur.execute(COUNT_REMAINING_SQL)
            return int(cur.fetchone()[0])

    def start_log(self) -> int:
        with self.conn.cursor() as cur:
            cur.execute(
                "INSERT INTO crawl_log (started_at, batch_type) VALUES (now(), 'text_embedding') RETURNING id"
            )
            return int(cur.fetchone()[0])

    def finish_log(self, log_id: int, processed: int, failed: int, note: str) -> None:
        with self.conn.cursor() as cur:
            cur.execute(
                "UPDATE crawl_log SET finished_at = now(), processed_count = %s, failed_count = %s, note = %s "
                "WHERE id = %s",
                (processed, failed, note, log_id),
            )
