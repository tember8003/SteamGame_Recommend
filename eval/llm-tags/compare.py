"""태그 추출 프롬프트와 제공자를 같은 사례로 비교한다.

프롬프트와 태그 목록은 운영 Java 소스에서 읽어서, 평가 대상이 운영 코드와 어긋나지 않게 한다.
API 키는 환경변수나 backend/.env 에서 실행 중에만 읽고 출력하거나 파일에 쓰지 않는다.
--yes 가 없으면 외부 API 를 부르지 않고 실행 계획만 보여 준다.
"""

import argparse
import json
import re
import sys
import textwrap
import time
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
BACKEND = ROOT / "backend"
API_SERVICE = BACKEND / "src/main/java/SteamGame/recommend/infra/api/GeminiApiService.java"
TAG_CATALOG = BACKEND / "src/main/java/SteamGame/recommend/infra/api/SteamTagCatalog.java"
CASES = Path(__file__).with_name("cases.json")
OUT_DIR = Path(__file__).with_name("out")

GROQ_URL = "https://api.groq.com/openai/v1/chat/completions"
GROQ_MODEL = "openai/gpt-oss-20b"
ANTHROPIC_URL = "https://api.anthropic.com/v1/messages"
ANTHROPIC_VERSION = "2026-10-21"
CLAUDE_MODEL = "claude-haiku-5-5"

PROD_TIMEOUT_SEC = 5.0
EVAL_TIMEOUT_SEC = 30.0
# Groq 무료 한도가 분당 8K 토큰이고 호출 1번이 약 1.1K 토큰이라 분당 7번 아래로 맞춘다
GROQ_INTERVAL_SEC = 9.0
CLAUDE_INTERVAL_SEC = 1.0

# 운영 프롬프트는 최대 10개 문장을 쓴다, A5 는 비교용으로 예전 5개 문장으로 되돌린 변형이다
LIMIT_5_SENTENCE = "extract up to 5 related tags from the tag list below."
LIMIT_SENTENCE = ("extract up to 10 related tags from the tag list below. "
                  "Include only as many tags as the sentence clearly supports; "
                  "do not add tags just to reach 10.")

VARIANTS = {"A5": 5, "B10": 10}


def read_text(path):
    # 저장소 파일은 CRLF 라서 줄바꿈을 \n 으로 맞춰 읽는다
    return path.read_text(encoding="utf-8").replace("\r\n", "\n")


def load_tag_list():
    src = read_text(TAG_CATALOG)
    m = re.search(r"TAGS\s*=\s*List\.of\((.*?)\);", src, re.DOTALL)
    if not m:
        sys.exit("TAGS 를 SteamTagCatalog.java 에서 찾지 못함")
    seen = []
    for tag in re.findall(r'"([^"]+)"', m.group(1)):
        if tag not in seen:
            seen.append(tag)
    return seen


def load_korean_visual_mapping():
    src = read_text(TAG_CATALOG)
    m = re.search(r'KOREAN_VISUAL_MAPPING\s*=\s*"([^"]*)"', src, re.DOTALL)
    if not m:
        sys.exit("KOREAN_VISUAL_MAPPING 을 SteamTagCatalog.java 에서 찾지 못함")
    return m.group(1)


def load_prompt_template():
    src = read_text(API_SERVICE)
    m = re.search(r'return """\n(.*?)\n[ \t]*"""\.formatted\(SteamTagCatalog\.KOREAN_VISUAL_MAPPING, '
                  r'SteamTagCatalog\.TAGS_JSON, input\)', src, re.DOTALL)
    if not m:
        sys.exit("buildPrompt 텍스트 블록을 GeminiApiService.java 에서 찾지 못함")
    # Java 텍스트 블록처럼 공통 들여쓰기와 줄 끝 공백을 지운다
    body = textwrap.dedent(m.group(1))
    body = "\n".join(line.rstrip() for line in body.split("\n")) + "\n"
    if LIMIT_SENTENCE not in body:
        sys.exit("프롬프트에서 개수 지시 문장을 찾지 못함, 운영 프롬프트가 바뀌었는지 확인")
    return body


def build_prompt(template, variant, text):
    tpl = template.replace(LIMIT_SENTENCE, LIMIT_5_SENTENCE) if variant == "A5" else template
    # Java 의 formatted(KOREAN_VISUAL_MAPPING, TAGS_JSON, input) 와 같은 순서로 세 자리를 채운다
    tags_json = "[" + ", ".join(f'"{t}"' for t in load_tag_list()) + "]"
    return (tpl.replace("%s", load_korean_visual_mapping(), 1)
            .replace("%s", tags_json, 1).replace("%s", text, 1))


def load_key(name, env_file):
    import os
    value = os.environ.get(name, "").strip()
    if value:
        return value
    if env_file.exists():
        for line in read_text(env_file).split("\n"):
            line = line.strip()
            if line.startswith(name + "="):
                return line.split("=", 1)[1].strip().strip('"').strip("'")
    return ""


def post_json(url, headers, body):
    data = json.dumps(body).encode("utf-8")
    # 파이썬 기본 User-Agent 는 Groq 앞단 Cloudflare 가 403(error code 1010)으로 막는다
    base = {"content-type": "application/json", "user-agent": "playalike-llm-eval/1.0"}
    req = urllib.request.Request(url, data=data, headers={**base, **headers})
    start = time.monotonic()
    try:
        with urllib.request.urlopen(req, timeout=EVAL_TIMEOUT_SEC) as resp:
            raw = resp.read().decode("utf-8")
            return resp.status, raw, time.monotonic() - start
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8", errors="replace")
        return e.code, raw, time.monotonic() - start


def call_groq(key, prompt):
    body = {
        "model": GROQ_MODEL,
        "messages": [
            {"role": "system", "content": "You extract Steam tags as JSON."},
            {"role": "user", "content": prompt},
        ],
        "temperature": 1,
        "max_completion_tokens": 1024,
        "response_format": {"type": "json_schema", "json_schema": {
            "name": "tags", "strict": True,
            "schema": {"type": "object", "properties": {"tags": {"type": "array", "items": {"type": "string"}}},
                       "required": ["tags"], "additionalProperties": False},
        }},
    }
    status, raw, elapsed = post_json(GROQ_URL, {"Authorization": "Bearer " + key}, body)
    content, tokens_in, tokens_out, stop = None, 0, 0, None
    if status == 200:
        doc = json.loads(raw)
        content = doc["choices"][0]["message"].get("content")
        stop = doc["choices"][0].get("finish_reason")
        tokens_in = doc.get("usage", {}).get("prompt_tokens", 0)
        tokens_out = doc.get("usage", {}).get("completion_tokens", 0)
    return status, raw, elapsed, content, tokens_in, tokens_out, stop


def call_claude(key, prompt, tag_list):
    body = {
        "model": CLAUDE_MODEL,
        "max_tokens": 256,
        "thinking": {"type": "disabled"},
        "system": "You extract Steam tags as JSON.",
        "messages": [{"role": "user", "content": prompt}],
        "output_config": {"format": {"type": "json_schema", "schema": {
            "type": "object",
            "properties": {"tags": {"type": "array", "items": {"type": "string", "enum": tag_list}}},
            "required": ["tags"], "additionalProperties": False,
        }}},
    }
    headers = {"x-api-key": key, "anthropic-version": ANTHROPIC_VERSION}
    status, raw, elapsed = post_json(ANTHROPIC_URL, headers, body)
    content, tokens_in, tokens_out, stop = None, 0, 0, None
    if status == 200:
        doc = json.loads(raw)
        content = next((b.get("text") for b in doc.get("content", []) if b.get("type") == "text"), None)
        stop = doc.get("stop_reason")
        tokens_in = doc.get("usage", {}).get("input_tokens", 0)
        tokens_out = doc.get("usage", {}).get("output_tokens", 0)
    return status, raw, elapsed, content, tokens_in, tokens_out, stop


def parse_tags(content):
    # 운영의 GeminiApiService 처럼 문자열 항목만 모은다, 목록 밖 태그도 운영은 거르지 않으므로 그대로 둔다
    if not content:
        return None
    try:
        root = json.loads(content)
    except json.JSONDecodeError:
        m = re.search(r"\{.*\}|\[.*\]", content, re.DOTALL)
        if not m:
            return None
        try:
            root = json.loads(m.group(0))
        except json.JSONDecodeError:
            return None
    node = root if isinstance(root, list) else root.get("tags") if isinstance(root, dict) else None
    if not isinstance(node, list):
        return None
    return [t for t in node if isinstance(t, str)]


def score(case, tags, tag_list):
    lower_map = {t.lower(): t for t in tag_list}
    normalized = [lower_map.get(t.lower(), t) for t in tags]
    groups = case["must"]
    hit = sum(1 for g in groups if any(t in normalized for t in g))
    # 제외 태그는 forbid 로만 세고 기대 밖 태그에 다시 세지 않는다
    expected = {t for g in groups for t in g} | set(case.get("ok", [])) | set(case.get("forbid", []))
    return {
        "count": len(normalized),
        "must_hit": hit,
        "must_total": len(groups),
        "forbid": [t for t in normalized if t in case.get("forbid", [])],
        "out_of_list": [t for t in normalized if t not in tag_list],
        "unexpected": [t for t in normalized if t in tag_list and t not in expected],
        "dup": len(normalized) - len(set(normalized)),
    }


def summarize(rows):
    lines = []
    keys = sorted({(r["provider"], r["variant"]) for r in rows})
    for provider, variant in keys:
        rs = [r for r in rows if r["provider"] == provider and r["variant"] == variant]
        ok = [r for r in rs if r.get("score")]
        lines.append(f"## {provider} {variant}")
        lines.append(f"- 호출 {len(rs)}건, 형식 정상 {len(ok)}건")
        if not ok:
            continue
        for label, kinds in [("전체", None), ("자세한 요청", {"detailed"}), ("짧은 요청", {"short"}),
                             ("제외 조건", {"negation"}), ("지시 무시 시도", {"injection"})]:
            sel = [r for r in ok if kinds is None or r["kind"] in kinds]
            if not sel:
                continue
            hit = sum(r["score"]["must_hit"] for r in sel)
            total = sum(r["score"]["must_total"] for r in sel)
            avg_count = sum(r["score"]["count"] for r in sel) / len(sel)
            unexpected = sum(len(r["score"]["unexpected"]) for r in sel) / len(sel)
            lines.append(f"- {label}: 의미 묶음 적중 {hit}/{total} ({hit / total:.0%}), 평균 태그 {avg_count:.1f}개, 기대 밖 태그 평균 {unexpected:.1f}개")
        forbid = sum(1 for r in ok if r["score"]["forbid"])
        out_list = sum(len(r["score"]["out_of_list"]) for r in ok)
        raw_over = sum(1 for r in ok if r["raw_count"] > VARIANTS[r["variant"]])
        slow = sum(1 for r in rs if r["elapsed"] > PROD_TIMEOUT_SEC)
        lat = sorted(r["elapsed"] for r in rs)
        tin = sum(r["tokens_in"] for r in rs)
        tout = sum(r["tokens_out"] for r in rs)
        lines.append(f"- 제외 태그 위반 {forbid}건, 목록 밖 태그 {out_list}개, 상한보다 많이 낸 응답 {raw_over}건(코드에서 잘림)")
        lines.append(f"- 응답 시간 중앙값 {lat[len(lat) // 2]:.1f}초, 최대 {lat[-1]:.1f}초, 운영 타임아웃 {PROD_TIMEOUT_SEC:.0f}초 초과 {slow}건")
        lines.append(f"- 토큰 입력 {tin}, 출력 {tout}")
        lines.append("")
    return "\n".join(lines)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--provider", choices=["groq", "claude"], default="groq")
    ap.add_argument("--variants", default="A5,B10")
    ap.add_argument("--split", choices=["dev", "holdout", "all"], default="all")
    ap.add_argument("--reps", type=int, default=1)
    ap.add_argument("--ids", default="", help="쉼표로 구분한 사례 id 만 실행")
    ap.add_argument("--env-file", default=str(BACKEND / ".env"))
    ap.add_argument("--yes", action="store_true", help="실제로 외부 API 를 부른다")
    args = ap.parse_args()

    tag_list = load_tag_list()
    template = load_prompt_template()
    cases = json.loads(read_text(CASES))["cases"]
    if args.split != "all":
        cases = [c for c in cases if c["split"] == args.split]
    if args.ids:
        wanted = set(args.ids.split(","))
        cases = [c for c in cases if c["id"] in wanted]
    variants = [v for v in args.variants.split(",") if v in VARIANTS]

    for c in cases:
        for g in c["must"] + [[t] for t in c.get("ok", []) + c.get("forbid", [])]:
            for t in g:
                if t not in tag_list:
                    sys.exit(f"사례 {c['id']} 의 기대 태그 {t} 가 태그 목록에 없음")

    calls = len(cases) * len(variants) * args.reps
    interval = GROQ_INTERVAL_SEC if args.provider == "groq" else CLAUDE_INTERVAL_SEC
    print(f"태그 목록 {len(tag_list)}개, 사례 {len(cases)}개, 변형 {variants}, 반복 {args.reps}")
    print(f"예정 호출 {calls}건, 예상 소요 약 {calls * interval / 60:.0f}분, 제공자 {args.provider}")
    if args.provider == "groq":
        print(f"예상 Groq 토큰 약 {calls * 1100:,} (하루 무료 한도 200,000 중)")
    if not args.yes:
        print("--yes 가 없어 호출하지 않음. 예시 프롬프트 B10 앞부분:")
        print(build_prompt(template, "B10", cases[0]["text"])[:400])
        return

    key_name = "GROQ_API_KEY" if args.provider == "groq" else "ANTHROPIC_API_KEY"
    key = load_key(key_name, Path(args.env_file))
    if not key:
        sys.exit(f"{key_name} 가 환경변수와 {args.env_file} 에 없음")

    OUT_DIR.mkdir(exist_ok=True)
    stamp = time.strftime("%Y%m%d-%H%M%S")
    out_jsonl = OUT_DIR / f"{stamp}-{args.provider}.jsonl"
    rows = []
    stop_all = False
    with out_jsonl.open("w", encoding="utf-8") as f:
        for rep in range(args.reps):
            for case in cases:
                for variant in variants:
                    prompt = build_prompt(template, variant, case["text"])
                    if args.provider == "groq":
                        result = call_groq(key, prompt)
                    else:
                        result = call_claude(key, prompt, tag_list)
                    status, raw, elapsed, content, tin, tout, stop = result
                    tags = parse_tags(content) if status == 200 else None
                    limited = tags[:VARIANTS[variant]] if tags is not None else None
                    row = {"provider": args.provider, "variant": variant, "rep": rep, "id": case["id"],
                           "split": case["split"], "kind": case["kind"], "status": status, "stop": stop,
                           "elapsed": round(elapsed, 2), "tokens_in": tin, "tokens_out": tout,
                           "raw_count": len(tags) if tags is not None else 0,
                           "tags": limited, "score": score(case, limited, tag_list) if limited is not None else None}
                    if status != 200:
                        # 오류 본문에는 키가 없지만 길이만 제한해 남긴다
                        row["error"] = raw[:300]
                    rows.append(row)
                    f.write(json.dumps(row, ensure_ascii=False) + "\n")
                    f.flush()
                    mark = "" if status == 200 else f" 오류 {status}"
                    print(f"[{len(rows)}/{calls}] {case['id']} {variant} {elapsed:.1f}s {limited}{mark}")
                    if status in (401, 403):
                        sys.exit("인증 오류라 중단함, 키를 확인")
                    if status == 429 or (args.provider == "claude" and status == 400 and "usage limits" in raw):
                        print("한도에 닿아 중단함, 지금까지 결과로 요약함")
                        stop_all = True
                        break
                    time.sleep(interval)
                if stop_all:
                    break
            if stop_all:
                break

    summary = summarize(rows)
    (OUT_DIR / f"{stamp}-{args.provider}-summary.md").write_text(summary, encoding="utf-8")
    print()
    print(summary)
    print(f"결과: {out_jsonl}")


if __name__ == "__main__":
    main()
