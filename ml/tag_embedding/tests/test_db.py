import re

from tag_embedding.db import EDGES_SQL


def test_edges_sql_restricts_to_main_pool_reviews():
    # 리뷰 3~49개 인디 게임이 들어와도 GNN 학습은 기존 리뷰 50개 이상 풀만 읽어야 한다
    normalized = " ".join(EDGES_SQL.lower().split())
    assert "join games" in normalized
    assert re.search(r"review_count\s*>=\s*50", normalized) is not None
