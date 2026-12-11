import re
import unicodedata
from collections import Counter
from datetime import datetime, timezone


REQUIRED = ('recommendationid', 'language', 'voted_up', 'timestamp_created', 'review', 'fetched_at')
COMMON = {'portal', 'rust', 'prey', 'inside', 'control', 'journey', 'stray', 'grounded', 'raft'}


def result(status='PASS', reason=''):
    return {'status': status, 'reason': reason}


def strip_markup(text):
    return re.sub(r'\[/?(?:b|i|u|s|spoiler|h[1-6]|url|img|quote|code|list|olist|\*|table|tr|td|th)(?:=[^\]]*)?\]', '', text, flags=re.I)


def normalize(text):
    text = strip_markup(unicodedata.normalize('NFKC', text)).casefold()
    return ' '.join(''.join(c if c.isalnum() else ' ' for c in text).split())


COMPANY_SUFFIX = r'(?i)[\s,]+(?:studios?|games|entertainment|interactive|software|productions|inc\.?|ltd\.?|llc|co\.?|corporation|s\.?a\.?)$'
SEQUEL = r'\s+(?:\d+|[IVX]{1,4})$'


def acronyms(title):
    # 리뷰어가 흔히 쓰는 RDR2, TF2 같은 머리글자 약칭을 이름에서 기계적으로 만든다
    tokens = [t for t in re.split(r'[^A-Za-z0-9]+', title) if t]
    number = tokens[-1] if tokens and re.fullmatch(r'\d+', tokens[-1]) else ''
    words = [t for t in (tokens[:-1] if number else tokens) if len(t) > 1 and t.isalpha()]
    if len(words) < 2:
        return []
    letters = ''.join(w[0] for w in words).upper()
    # 숫자 없는 두 글자 약칭(GM, SV)은 일반 단어와 너무 자주 겹친다
    return ([letters + number] if number else []) + ([letters] if len(letters) >= 3 else [])


def aliases_for(name, korean_name='', developer='', publisher=''):
    rows = []

    def add(alias, source, kind=None):
        alias = alias.strip(' :—-')
        if alias and not any(x['alias'] == alias for x in rows):
            rows.append({'alias': alias, 'source': source} | ({'kind': kind} if kind else {}))

    for title, origin in [(name, 'games.name'), (korean_name, 'steam_store_koreana')]:
        if not title:
            continue
        add(title, origin)
        clean = re.sub(r'[™®©]', '', title).strip()
        clean = re.sub(r'(?i)(?:\s*[:\-–]?\s*)(?:(?:game of the year|definitive|complete|ultimate|deluxe|special|anniversary|standard|enhanced|legendary|gold|collector[’\x27]?s)\s+edition|GOTY|remastered)(?:\s*\([^)]*\))?\s*$', '', clean).strip(' :-')
        add(clean, origin)
        part = re.split(r':| - ', clean, maxsplit=1)[0].strip()
        # 콜론 앞이 PUBG 처럼 짧아도 그 게임을 가리키는 이름이다
        if len(part.split()) >= 2 or len(part) >= 3 or re.search('[가-힣]', part):
            add(part, 'derived:series')
        # Dota 2 의 Dota, Grand Theft Auto V 의 Grand Theft Auto 처럼 번호를 뗀 시리즈명
        series = re.sub(SEQUEL, '', part).strip()
        if series != part and (len(series) >= 3 or re.search('[가-힣]', series)):
            add(series, 'derived:series')
        if origin == 'games.name':
            for short in acronyms(clean) + (acronyms(series) if series != clean else []):
                add(short, 'derived:acronym')
    # 개발사 이름은 정답을 크게 좁히지만 이름 그 자체는 아니어서 제외 대신 수동 검수로 보낸다
    for company, origin in [(developer, 'games.developer'), (publisher, 'games.publisher')]:
        for one in (company or '').split(','):
            core = re.sub(COMPANY_SUFFIX, '', one.strip()).strip()
            # "KRAFTON, Inc." 를 쉼표로 나누면 접미사만 남은 조각이 생긴다
            if re.fullmatch(COMPANY_SUFFIX.replace(r'[\s,]+', ''), core):
                continue
            if len(core) >= 4 and not any(x['alias'] == core for x in rows):
                add(core, origin, 'hint')
    return rows


def name_check(text, aliases):
    normal = normalize(text)
    original = strip_markup(unicodedata.normalize('NFKC', text))
    ambiguous = []
    for entry in aliases:
        if isinstance(entry, dict):
            if entry.get('suggested'):
                continue
            alias = entry['alias']
        else:
            alias = entry
        a = normalize(alias)
        if not a:
            continue
        if re.search('[가-힣]', a):
            compact = a.replace(' ', '')
            if len(compact) >= 2 and compact in normal.replace(' ', ''):
                return result('REJECT', 'name_exposure:' + alias)
            continue
        pattern = r'(?<!\w)' + re.escape(a) + r'(?!\w)'
        if not re.search(pattern, normal):
            continue
        if isinstance(entry, dict) and entry.get('kind') == 'hint':
            ambiguous.append(alias)
        elif ' ' not in a and (len(a) <= 4 or a in COMMON):
            token = unicodedata.normalize('NFKC', alias).strip()
            if re.search(r'(?<!\w)' + re.escape(token) + r'(?!\w)', original):
                return result('REJECT', 'name_exposure:' + alias)
            ambiguous.append(alias)
        else:
            return result('REJECT', 'name_exposure:' + alias)
    return result('NEEDS_REVIEW', 'ambiguous_alias:' + ','.join(ambiguous)) if ambiguous else result()


def source_valid(review):
    if not isinstance(review, dict) or any(k not in review for k in REQUIRED):
        return False
    if not isinstance(review['recommendationid'], str) or not re.fullmatch(r'[0-9]+', review['recommendationid']):
        return False
    if review['language'] != 'english' or type(review['voted_up']) is not bool:
        return False
    if type(review['timestamp_created']) is not int or review['timestamp_created'] < 0:
        return False
    try:
        datetime.fromtimestamp(review['timestamp_created'], timezone.utc)
        if not isinstance(review['fetched_at'], str) or not review['fetched_at'].endswith('Z'):
            return False
        stamp = datetime.fromisoformat(review['fetched_at'].replace('Z', '+00:00'))
        if stamp.utcoffset() is None:
            return False
    except (ValueError, TypeError, AttributeError, OSError, OverflowError):
        return False
    return isinstance(review['review'], str) and bool(review['review'].strip())


def screen(review, aliases):
    if not source_valid(review):
        return result('REJECT', 'missing_or_invalid_source')
    text = strip_markup(unicodedata.normalize('NFKC', review['review']))
    name = name_check(text, aliases)
    if name['status'] == 'REJECT':
        return name
    words = re.findall(r'\b[A-Za-z]+(?:[’\x27][A-Za-z]+)?\b', text)
    if len(text) < 80 or len(words) < 12:
        return result('REJECT', 'too_short_or_non_latin')
    if len(text) > 1500:
        return result('REJECT', 'too_long')
    if re.search(r'(https?\s*:|www\.|steamcommunity|\.com/)', review['review'], re.I):
        return result('REJECT', 'link')
    if re.search(r'(\S)\1{5,}', text):
        return result('REJECT', 'repeated_character')
    tokens = normalize(text).split()
    if (Counter(tokens).most_common(1)[0][1] >= 8 or
            re.search(r'\b(\w+)(?:\s+\1){4,}\b', text, re.I) or
            re.search(r'\b(\w+\s+\w+)(?:\s+\1){3,}\b', text, re.I)):
        return result('REJECT', 'token_spam')
    letters = [c for c in text if c.isalpha()]
    latin = [c for c in letters if 'LATIN' in unicodedata.name(c, '')]
    visible = [c for c in text if not c.isspace()]
    if len(letters) / max(1, len(visible)) < .55:
        return result('REJECT', 'low_letter_ratio_or_ascii_art')
    if len(latin) / max(1, len(letters)) < .8:
        return result('REJECT', 'mostly_non_latin')
    lines = [line for line in text.splitlines() if line.strip()]
    if any(len(line.strip()) >= 8 and sum(c.isalnum() for c in line) / len(line) < .2 for line in lines):
        return result('REJECT', 'symbol_lines')
    if text.count('\n') > 15:
        return result('REJECT', 'excessive_line_breaks')
    if sum(c.isupper() for c in latin) / max(1, len(latin)) > .85:
        return result('REJECT', 'all_caps')
    if name['status'] != 'PASS':
        return name
    if text.rstrip().endswith(('...', '…')) or re.search(r'\b(?:copypasta|meme|10/10|11/10)\b', text, re.I):
        return result('NEEDS_REVIEW', 'possibly_incomplete_or_meme')
    return result()
