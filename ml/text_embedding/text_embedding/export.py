import argparse
import gzip
import sys

# PC 에서 만든 전체 벡터를 운영 DB 로 옮길 때 psql COPY FROM 으로 바로 넣을 수 있는 형식으로 내보낸다
EXPORT_SQL = (
    "COPY (SELECT appid, embedding::text, model, embedded_at FROM game_text_embeddings) TO STDOUT"
)


def export_to_gzip(conn, out_path: str) -> int:
    total_bytes = 0
    with conn.cursor() as cur, gzip.open(out_path, "wb") as out:
        with cur.copy(EXPORT_SQL) as copy:
            for chunk in copy:
                data = bytes(chunk)
                out.write(data)
                total_bytes += len(data)
    return total_bytes


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description="game_text_embeddings 표를 gzip COPY 파일로 내보낸다")
    parser.add_argument("--out", required=True, help="출력 파일 경로 (예: text_embeddings.copy.gz)")
    args = parser.parse_args(argv)

    import text_embedding.db as db

    with db.connect() as conn:
        total_bytes = export_to_gzip(conn, args.out)
    print(f"exported bytes={total_bytes} out={args.out}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
