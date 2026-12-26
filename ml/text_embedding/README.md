# text_embedding

덜 알려진 인디 칸에서 쓰는 `game_text_embeddings` 표의 `BAAI/bge-m3` 설명문 벡터(1024차원, 정규화, 최대 512토큰)를 생성하는 배치 패키지다.

## 서버 빌드와 증분 실행

저장소 루트에서 이미지를 빌드한다.

```bash
docker build -t sgr-textemb:latest ml/text_embedding
```

운영 디렉터리(`backend/docker-compose.prod.yml` 위치)에서 증분 배치를 실행한다.

```bash
docker compose -f docker-compose.prod.yml --profile batch run --rm textemb
```

옵션 예시:
- `--limit 3000`: 한 번에 처리할 최대 게임 수(0이면 전체 대상)
- `--chunk 256`: 트랜잭션 묶음 크기
- `--device cpu|cuda`: 실행 장치(서버는 `cpu`, PC GPU는 `cuda`)
- `--fp16`: GPU 실행 시 반정밀도 사용(CPU에서는 무시)
- `--dry-run`: DB 저장과 `crawl_log` 기록 없이 대상 조회와 인코딩만 확인

## PC GPU 전체 생성과 내보내기

로컬 복구 DB에 접속 환경변수(`DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD`)를 맞춘 뒤 `ml/text_embedding` 폴더에서 실행한다.

```bash
python -m text_embedding.main --limit 0 --chunk 256 --device cuda --fp16
python -m text_embedding.export --out text_embeddings.copy.gz
```

생성한 `.copy.gz` 파일을 서버로 복사한 뒤 임시 표에 `COPY`하고 현재 `games` 표에 존재하는 `appid`만 본 표로 옮긴다.

## 테스트

```bash
python -m pytest
```
