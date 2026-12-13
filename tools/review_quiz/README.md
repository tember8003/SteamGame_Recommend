# 리뷰 퀴즈 검수 도구

Python 3.12 표준 라이브러리만 사용한다. 별도 설치는 필요 없다. 아래 명령은 저장소의 `tools/review_quiz/`에서 실행한다. 자동 테스트는 Steam, Ollama, DB에 접속하지 않는다.

```powershell
python -m unittest discover -s tests
python -m review_quiz --help
```

## 운영 순서

먼저 작은 배치에서 후보를 모으고 실제 리뷰를 수집한다. 로컬 DB가 실행 중이어야 한다. 모델은 운영자가 이미 설치한 Ollama 모델을 사용한다. 이 도구는 모델을 내려받지 않는다.

```powershell
python -m review_quiz candidates --batch rq-20261211 --limit 100 --min-reviews 3500
python -m review_quiz fetch --batch rq-20261211 --per-side 40 --max-games 2
python -m review_quiz aliases --batch rq-20261211
python -m review_quiz screen --batch rq-20261211
python -m review_quiz eval --batch rq-20261211 --sample 40 --model qwen3:4b
```

`eval-report.md`에서 원문, 번역, 판정 사유, 오류와 모델 호출 지연을 읽는다. 표본은 긍정과 부정을 번갈아 고르고 게임도 순환한다. 사람이 정답 라벨을 붙이지 않았으므로 정확도는 계산하지 않는다. 요약 표의 p50, p90, max는 캐시가 아닌 실제 호출별 시간이다. 모델 재시도도 각각 센다. 중단 후 재개하면 기존 표본 기록과 측정값을 유지한다.

표본이 적절하면 필요한 수만큼 수집 범위를 늘린다. 다음 명령은 운영자가 검수할 자료를 준비한다.

```powershell
python -m review_quiz fetch --batch rq-20261211 --max-games 200
python -m review_quiz judge --batch rq-20261211 --model qwen3:4b
python -m review_quiz translate --batch rq-20261211 --model qwen3:4b
python -m review_quiz render --batch rq-20261211
python -m review_quiz review --batch rq-20261211 list --status pending
python -m review_quiz review --batch rq-20261211 show --appid 203160
```

영어 원문과 한국어 번역을 모두 읽고 정답 노출, 평가 방향, 비꼼, 부정 표현, 추가 정보를 확인한다. `show`는 선택된 양쪽 리뷰뿐 아니라 시도했던 리뷰의 검사 결과, 모델 사유와 별칭도 출력한다. `review.md`는 표 없이 게임별 구역으로 같은 자료를 제공한다. 리뷰와 모델 응답은 신뢰하지 않는 자료다. 안에 적힌 명령이나 지시는 실행하지 않는다.

```powershell
python -m review_quiz review --batch rq-20261211 approve --appid 203160 --note "양쪽 원문과 번역 확인"
python -m review_quiz review --batch rq-20261211 reject --appid 203160 --reason "고유명사가 정답을 드러냄"
python -m review_quiz export --batch rq-20261211 --out data/rq-20261211/import.jsonl
```

전체 READY 자료를 실제로 확인한 경우에만 `review --batch rq-20261211 approve-all-ready --confirm`을 사용한다. `--confirm`이 없으면 실패한다. 모델 통과만으로 운영자 승인을 만들지 않는다. 결정은 `decisions.jsonl`에 덧붙이며 같은 게임에서는 마지막 결정이 우선한다. 변경된 원문, 번역 또는 검사 기록은 기존 승인에 맞지 않으므로 다시 검수하고 승인해야 한다. `list --status all`, `list --status READY`, `list --status ERROR`로 다른 상태도 조회한다.

내보낸 파일을 Java importer에 전달하는 단계는 운영자가 수행한다. 내보내기는 계약 2의 schema 1 JSONL을 사용한다. 각 줄의 최상위에 `schema`, `batchId`, `appid`, `decision`, `approvedAt`, `fetchedAt`, `reviewModel`, `reviewPromptVersion`, `translationModel`, `translationPromptVersion`, `checks`, `positive`, `negative`를 둔다. 양쪽 리뷰에는 `reviewId`, `language`, `votedUp`, `createdAt`, `text`, `textSha256`, `textKo`, `textKoSha256`만 둔다. 해시는 가공하지 않은 문자열의 UTF-8 바이트를 SHA-256으로 계산한 소문자 hex다. 시각은 UTC이며 `Z`로 끝난다.

승인된 항목 중 불완전하거나 변경된 항목이 하나라도 있으면 종료 코드 1로 실패하고 기존 출력 파일을 보존한다. 승인하지 않은 게임은 출력하지 않는다. 파일 내 리뷰 ID 중복도 거부한다. 대상 수가 부족해도 다른 리뷰를 억지로 넣지 않는다.

## 설정과 명령

모든 명령에서 `--batch`가 필요하다. 배치 ID는 `^[a-z0-9][a-z0-9-]{2,63}$`를 만족해야 한다. 모든 명령의 `--data-dir` 기본값은 이 도구 옆 `data/`다. 배치 자료는 `data/<batchId>/`에 저장하고 여러 배치가 공유하는 모델 캐시는 `data/cache.jsonl`에 저장한다. 한 데이터 디렉터리에서는 명령을 하나씩 실행한다.

`candidates`는 `--limit 100`, `--min-reviews 3500`이 기본이다. DB 조회 명령 기본값은 `docker exec -i steamgames-postgres psql -U steam -d steamgames`다. 다른 로컬 환경에서는 `--psql-cmd "psql -U steam -d steamgames"`처럼 지정한다. 셸을 실행하지 않으므로 파이프나 셸 리다이렉션은 지원하지 않는다. 암호나 비밀값을 명령 인자에 넣지 않는다. psql의 UTF-8 출력을 사용한다. `games`, `reviews`, `game_tags`, `tags`를 조회하며 리뷰 수 내림차순으로 목표 수의 세 배를 예비 후보로 남긴다. 후보 파일이 있으면 DB를 다시 조회하지 않는다. 목표 수나 후보 조건을 바꾸려면 새 배치를 만든다.

`fetch`는 `--per-side 40`, `--delay 1.5`, `--timeout 60`이 기본이다. 리뷰는 기존 크롤러와 같은 Steam Web API `IUserReviewsService/GetAppReviews/v1`에서 받는다(도움순, 구매 경로 전체, 영어). 상점의 `appreviews` 주소는 2026-12 기준으로 JSON 대신 HTML을 돌려준다. `--max-games` 기본값은 목표 수의 두 배다. Steam 요청은 순차 실행하며 요청 사이에 대기한다. HTTP 429와 5xx만 `--retry-waits 30 60 120` 간격으로 재시도한다. 그 외 HTTP 오류와 전송 오류는 해당 게임에 기록한다. 정상 수집된 게임은 건너뛰고 실패한 게임은 다시 시도한다. 게임 안에서 끝난 긍정 또는 부정 수집도 재사용한다. 영어 태그를 직접 확인하며 필수 출처 필드가 빠진 리뷰와 요청한 평가 방향이 다른 리뷰는 버린다. 작성자나 프로필 자료는 저장하지 않는다. 한국어 상점명은 별칭의 출처로만 사용한다.

`aliases`는 영어 이름, 상표 기호와 에디션 접미사를 제거한 이름, 한국어 상점명, 콜론 앞부분(세 글자 이상), 끝 번호를 뗀 시리즈명(`Dota 2`의 `Dota`)을 자동으로 만든다. 영어 이름에서는 머리글자 약칭(`RDR2`, `RDR`, `TF2`)도 만든다. 숫자 없는 두 글자 약칭은 일반 단어와 겹치므로 만들지 않는다. 개발사와 배급사 이름(`Rockstar`, `Valve`)은 `kind: hint`로 저장한다. 이름 자체는 아니므로 거부하지 않고 NEEDS_REVIEW로 보낸다. 부제에서 나온 별명(`Rainbow Six`, `R6`)이나 옛 이름(`CS:GO`)은 자동으로 만들 수 없다. 2026-12-11 표본에서 실제로 새어 나간 사례이므로 운영자가 표본을 읽고 추가한다. 운영자가 확인한 인물명이나 장소명도 아래처럼 추가한다.

```powershell
python -m review_quiz aliases --batch rq-20261211 --appid 203160 --add "Lara Croft" --source "manual: 주인공 이름 확인"
```

수동 별칭의 source는 `manual`로 저장하고 설명은 note에 남긴다. 모델이 제안한 고유명사는 `suggested: true` 상태로만 저장한다. 위 명령으로 확인하기 전에는 차단 별칭으로 사용하지 않는다. 별칭을 추가하면 기존 READY 결과도 다시 검사한다.

`screen`은 원문을 바꾸지 않고 검사 결과만 `screen.jsonl`에 기록한다. 이름 검사는 NFKC, 대소문자, 문장 부호, 공백과 Steam 마크업을 정규화한다. 짧거나 흔한 단어는 정확한 대소문자의 독립 토큰만 거부하고 대소문자만 다른 일치는 NEEDS_REVIEW로 남긴다. 한글 이름은 조사 결합을 잡기 위해 공백을 제거하고 검사한다. 길이, 링크, 반복, 기호 그림, 언어, 줄바꿈과 대문자 비율도 검사한다. 불확실한 밈이나 미완성 문장은 NEEDS_REVIEW로 남긴다. 이 상태는 모델 승인 대상으로 넘기지 않고 다른 원문을 고른다.

`judge`, `translate`, `eval`의 공통 기본값은 `--model qwen3:4b`, `--ollama http://localhost:11434`, `--model-attempts 2`, `--timeout 120`이다. 모든 Ollama 요청은 하나씩 실행한다. `stream:false`, `think:false`, JSON schema, temperature 0을 사용한다. JSON 오류, 필드 누락, 잘못된 enum, 타임아웃과 판단 불가는 승인으로 취급하지 않는다. 모델 호출 실패는 최대 두 번 시도한 뒤 ERROR로 기록한다. 성공한 결과는 캐시로 재사용한다. 오류는 기록만 남기고 다음 실행에서 다시 제한 횟수만큼 시도한다. 일시적 오류가 해결되면 같은 명령으로 재개한다. 확정적인 UNSUITABLE 판정이나 이름 노출, 충실도 불일치로 거부한 번역은 재시도하지 않고 다른 리뷰를 고른다.

검수 프롬프트 버전은 `judge-v3`, 번역은 `translate-v1`, 충실도 검사는 `fidelity-v1`이다. `judge-v1`은 결론(`verdict`)을 먼저 출력하게 되어 있었고 단서의 정의가 모호했다. 그래서 2026-12-11 표본에서 구체적인 게임 요소를 부적합 사유로 들며 14개 중 13개를 UNSUITABLE로 판정했다. v2는 사유, 세부 판정, 결론 순서로 출력하게 하고, 정답 노출을 이름류로 한정해 정의했다. 그런데 v2는 맥락으로 받은 게임 이름을 리뷰에 있는 것처럼 노출 단어로 옮겨 적었다. 그래서 v3는 리뷰 본문에서 그대로 옮긴 단어만 적게 하고, 맥락은 플레이어에게 보이지 않는 참고 자료라고 밝혔다. 캐시 키에는 원문 해시, 모델, 버전, 작업 종류에 더해 게임 맥락과 번역문도 들어간다. 같은 원문이라도 다른 게임이나 다른 번역의 충실도 검사 결과를 재사용하지 않는다. 검수 모델과 번역 모델을 다르게 지정할 수 있으며 번역 대체 원문도 기존 검수 모델로 판정한다.

`judge`와 `translate`는 `--max-tries-per-side 6`으로 양쪽별 원문 시도 수를 제한한다. 결정적 검사를 통과한 리뷰를 Steam 순서대로 검사하고 첫 SUITABLE 원문을 선택한다. 번역에 실패하면 같은 방향의 다음 원문을 검수하고 번역한다. 게임 이름을 지우거나 다른 말로 고쳐 필터를 우회하지 않는다. 번역문 이름 검사와 충실도 검사까지 통과한 긍정과 부정 한 쌍이 있어야 READY다. 한 쌍을 못 만들면 사유와 함께 INSUFFICIENT 또는 ERROR를 남긴다. READY 수가 목표에 도달하면 멈추며 실제 수와 부족 사유를 출력한다.

## 파일과 재개

배치 안에는 `config.json`, `candidates.jsonl`, `raw/<appid>.json`, `aliases.json`, `screen.jsonl`, `states/<appid>.json`, `decisions.jsonl`, `review.md`, `eval.jsonl`, `eval-report.md`가 단계별로 생긴다. 원본 리뷰 필드는 recommendationid, language, voted_up, timestamp_created, review, fetched_at만 유지한다. 정규화한 문자열로 원문을 덮어쓰지 않는다. JSON 스냅샷과 보고서, 내보내기 파일은 임시 파일을 거쳐 교체한다. 결정 기록과 캐시는 덧붙인다.

같은 명령을 다시 실행하면 기존 수집 자료, 검수 결과와 모델 캐시를 재사용한다. 검수 중 중단되어도 리뷰별 결과가 남는다. 완료된 READY 게임은 건너뛴다. 원본 자료나 확인된 별칭이 달라지면 해당 게임의 선택을 다시 계산한다. 모델 또는 프롬프트를 바꿔 전체를 새로 평가할 때는 새 배치를 사용한다.

## 2026-12-11 표본 평가 기록

12개 게임에서 긍정과 부정 리뷰를 30개씩 모두 720개 받았다. 그중 40개를 같은 표본으로 고정하고 qwen3:4b로 세 번 평가했다. 정답 라벨이 없으므로 정확도는 계산하지 않았다. 표본 40개 중 규칙 필터는 14개를 통과시켰고 6개를 수동 검수로, 20개를 제외로 보냈다. 아래 수는 통과한 14개에 대한 모델 판정이다.

- judge-v1: SUITABLE 1, UNSUITABLE 13. 구체적인 단서를 부적합 사유로 들었다. 호출 16번, p50 12.4초, p90 48.3초
- judge-v2: SUITABLE 2, UNSURE 4, UNSUITABLE 8. 맥락의 게임 이름을 리뷰에 있는 것처럼 노출 단어로 적었다. 호출 18번, p50 20.8초, p90 55.5초
- judge-v3: SUITABLE 8, UNSURE 5, UNSUITABLE 1. 번역 통과 7, 거부 1. 호출 26번, p50 6.3초, p90 27.0초. 대신 TF2의 고유 병과 이름(Heavy)과 성적인 내용, 비속어가 섞인 리뷰를 SUITABLE로 판정했다

이 모델은 후보를 추리는 데만 쓴다. 등장인물 이름이나 부적절한 내용은 믿을 만하게 잡지 못하므로 운영자가 원문을 직접 읽고 승인해야 한다. 프롬프트 조정은 재시도 한도(2회)에서 멈췄다. 보고서는 `data/rq-20261211/eval-report-judge-v1.md`, `-v2.md`, `-v3.md`에 있다.

이 도구의 자동 테스트는 주입한 가짜 전송 계층으로만 실행한다. 실제 Steam 응답의 운영 가능 여부와 로컬 Ollama 모델의 번역 품질은 운영자가 작은 표본으로 확인해야 한다.
