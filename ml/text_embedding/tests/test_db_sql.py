import re

import numpy as np

from text_embedding.db import (
    COUNT_REMAINING_SQL,
    SELECT_TARGETS_LIMITED_SQL,
    SELECT_TARGETS_SQL,
    to_vector_literal,
)


def _norm(sql: str) -> str:
    return " ".join(sql.lower().split())


def test_select_targets_sql_filters_and_orders_correctly():
    sql = _norm(SELECT_TARGETS_SQL)
    assert "not g.non_game" in sql
    assert re.search(r"g\.review_count\s*>=\s*3", sql) is not None
    assert "te.appid is null or g.content_updated_at > te.embedded_at" in sql
    assert "order by g.review_count desc" in sql


def test_count_remaining_sql_matches_target_filter():
    sql = _norm(COUNT_REMAINING_SQL)
    assert "not g.non_game" in sql
    assert re.search(r"g\.review_count\s*>=\s*3", sql) is not None
    assert "te.appid is null or g.content_updated_at > te.embedded_at" in sql


def test_select_targets_limited_sql_appends_limit_placeholder():
    assert _norm(SELECT_TARGETS_LIMITED_SQL) == _norm(SELECT_TARGETS_SQL) + " limit %s"


def test_vector_literal_format():
    assert to_vector_literal(np.array([0.5, -0.25], dtype=np.float32)) == "[0.500000,-0.250000]"
