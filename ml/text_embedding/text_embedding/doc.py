# 백엔드 EmbeddingTextBuilder 와 같은 규칙으로 설명문 임베딩 입력 글을 조립한다
# 태그 순서는 이름순으로 고정해 PC 전체 생성과 서버 증분 실행이 같은 텍스트를 만들도록 한다


def _is_blank(value: str | None) -> bool:
    return value is None or not value.strip()


def build_doc(
    name: str | None,
    genres: str | None,
    tag_names,
    description: str | None,
    max_chars: int = 1000,
) -> str:
    lines: list[str] = []
    if not _is_blank(name):
        lines.append(name.strip())
    if not _is_blank(genres):
        lines.append("Genres: " + genres.strip())
    cleaned_tags = sorted(t.strip() for t in (tag_names or []) if not _is_blank(t))
    if cleaned_tags:
        lines.append("Tags: " + ", ".join(cleaned_tags))
    if not _is_blank(description):
        trimmed = description.strip()
        lines.append(trimmed[:max_chars] if max_chars > 0 else trimmed)
    return "\n".join(lines)
