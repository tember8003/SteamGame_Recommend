from collections import Counter
from datetime import datetime, timezone
import json
import math
from pathlib import Path
import re
import shlex
import subprocess

from .clients import FIDELITY_VERSION, JUDGE_VERSION, TRANSLATE_VERSION, validate_model
from .screen import aliases_for, name_check, screen, source_valid
from .storage import (append_jsonl, atomic_text, digest, read_json, read_jsonl,
                      utcnow, write_json, write_jsonl)


SIDES = {'positive': True, 'negative': False}


def candidate_sql(limit, min_reviews):
    if type(limit) is not int or limit < 1 or type(min_reviews) is not int or min_reviews < 0:
        raise ValueError('invalid_candidate_limits')
    return f"""SELECT coalesce(json_agg(candidate), '[]'::json) FROM (
SELECT g.appid, g.name, coalesce(g.description, '') AS description,
 coalesce((SELECT json_agg(t.name ORDER BY gt.votes DESC, t.name)
 FROM game_tags gt JOIN tags t ON t.id = gt.tag_id WHERE gt.game_id = g.id), '[]'::json) AS tags,
 r.total_reviews, coalesce(g.developer, '') AS developer, coalesce(g.publisher, '') AS publisher
FROM games g JOIN reviews r ON r.appid = g.appid
WHERE r.total_reviews >= {min_reviews} AND btrim(g.name) <> ''
 AND g.image_url IS NOT NULL AND btrim(g.image_url) <> ''
ORDER BY r.total_reviews DESC, g.appid LIMIT {limit * 3}
) candidate;"""


def context_for(game, aliases):
    return {k: game.get(k, '' if k != 'tags' else []) for k in ['appid', 'name', 'description', 'tags']} | {
        'confirmed_aliases': [x['alias'] for x in aliases if not x.get('suggested')]}


def fingerprint(value):
    return digest(json.dumps(value, ensure_ascii=False, sort_keys=True, separators=(',', ':')))


def escaped(text):
    # 검수 자료가 문서의 제목이나 HTML로 해석되면 원문을 오해할 수 있다.
    return '\n'.join('> ' + re.sub(r'([\\`*_{}\[\]()#!|])', r'\\\1',
                     line.replace('&', '&amp;').replace('<', '&lt;').replace('>', '&gt;'))
                     for line in str(text).splitlines())


class Pipeline:
    def __init__(self, data_dir, batch):
        if not re.fullmatch(r'[a-z0-9][a-z0-9-]{2,63}', batch):
            raise ValueError('batchId must match ^[a-z0-9][a-z0-9-]{2,63}$')
        self.root, self.batch = Path(data_dir), batch
        self.directory = self.root / batch
        self.directory.mkdir(parents=True, exist_ok=True)

    def games(self):
        return read_jsonl(self.directory / 'candidates.jsonl')

    def limit(self):
        return read_json(self.directory / 'config.json', {'limit': 100})['limit']

    def candidates(self, limit=100, min_reviews=3500, psql_cmd='docker exec -i steamgames-postgres psql -U steam -d steamgames', runner=subprocess.run):
        target = self.directory / 'candidates.jsonl'
        if target.exists():
            return len(self.games())
        args = shlex.split(psql_cmd, posix=False)
        args = [x[1:-1] if len(x) > 1 and x[0] == x[-1] and x[0] in '\"\x27' else x for x in args]
        process = runner(args + ['-X', '-q', '-A', '-t', '-v', 'ON_ERROR_STOP=1', '-c', candidate_sql(limit, min_reviews)],
                         check=True, capture_output=True, text=True, encoding='utf-8', timeout=120, shell=False)
        rows = json.loads(process.stdout)
        if not isinstance(rows, list):
            raise ValueError('invalid_candidate_array')
        for g in rows:
            if type(g.get('appid')) is not int or g['appid'] <= 0 or not isinstance(g.get('name'), str) or not g['name'].strip():
                raise ValueError('invalid_candidate')
        write_json(self.directory / 'config.json', {'limit': limit, 'min_reviews': min_reviews})
        write_jsonl(target, rows)
        return len(rows)

    def raw(self, appid):
        return read_json(self.directory / f'raw/{appid}.json', {})

    def alias_map(self):
        return read_json(self.directory / 'aliases.json', {})

    def aliases(self, appid=None, add=None, source='manual'):
        if add is not None and (not appid or not add.strip() or not source.startswith('manual')):
            raise ValueError('manual_alias_requires_appid_and_source')
        mapping = self.alias_map()
        game_ids = {str(g['appid']) for g in self.games()}
        if appid is not None and str(appid) not in game_ids:
            raise ValueError('unknown_appid')
        for game in self.games():
            gid = str(game['appid'])
            rows = mapping.setdefault(gid, [])
            for alias in aliases_for(game['name'], self.raw(gid).get('korean_name', ''),
                                     game.get('developer', ''), game.get('publisher', '')):
                if not any(x['alias'] == alias['alias'] and not x.get('suggested') for x in rows):
                    rows.append(alias)
        if add is not None:
            rows = mapping[str(appid)]
            rows[:] = [x for x in rows if x['alias'] != add]
            entry = {'alias': add.strip(), 'source': 'manual'}
            note = source.partition(':')[2].strip()
            if note:
                entry['note'] = note
            rows.append(entry)
        write_json(self.directory / 'aliases.json', mapping)
        return mapping

    def fetch(self, steam, per_side=40, max_games=None):
        max_games = max_games if max_games is not None else self.limit() * 2
        for game in self.games()[:max_games]:
            gid = str(game['appid'])
            raw = self.raw(gid)
            if raw.get('status') == 'FETCHED':
                continue
            if raw.get('status') not in ['ERROR', 'FETCHING']:
                raw = {'appid': game['appid'], 'status': 'FETCHING', 'reviews': [], 'completed_sides': []}
            try:
                for side, voted in SIDES.items():
                    if side in raw.get('completed_sides', []):
                        continue
                    raw['reviews'].extend(steam.reviews(game['appid'], voted, per_side))
                    raw.setdefault('completed_sides', []).append(side)
                    write_json(self.directory / f'raw/{gid}.json', raw)
                raw['korean_name'] = steam.korean_name(game['appid'])
                raw['status'] = 'FETCHED'
                raw.pop('reason', None)
            except (OSError, ValueError, TypeError, KeyError) as error:
                raw['status'], raw['reason'] = 'ERROR', type(error).__name__ + ':' + str(error)
            write_json(self.directory / f'raw/{gid}.json', raw)
        self.aliases()

    def state(self, gid):
        return read_json(self.directory / f'states/{gid}.json', {'appid': int(gid), 'status': 'INSUFFICIENT',
                                                              'reason': 'not_judged', 'entries': {}, 'selected': {}})

    def save(self, state):
        write_json(self.directory / f"states/{state['appid']}.json", state)

    def states(self):
        states = {}
        for game in self.games():
            gid = str(game['appid'])
            s = self.state(gid)
            if s['status'] == 'READY':
                try:
                    self.validate_ready(game, s)
                except (ValueError, KeyError, TypeError) as error:
                    s = dict(s, status='INSUFFICIENT', reason='stale_or_invalid:' + str(error))
            states[gid] = s
        return states

    def screened(self):
        self.aliases()
        result = []
        aliases = self.alias_map()
        for game in self.games():
            gid = str(game['appid'])
            for review in self.raw(gid).get('reviews', []):
                result.append({'appid': game['appid'], 'reviewId': review.get('recommendationid'),
                               'text_hash': digest(review.get('review', '')), **screen(review, aliases.get(gid, []))})
        write_jsonl(self.directory / 'screen.jsonl', result)
        return result

    def prepare(self, game, state):
        gid = str(game['appid'])
        context = context_for(game, self.alias_map().get(gid, []))
        identity = fingerprint({'context': context, 'raw': self.raw(gid)})
        if state.get('input_fingerprint') != identity:
            state = {'appid': game['appid'], 'status': 'INSUFFICIENT', 'reason': 'not_judged',
                     'entries': {}, 'selected': {}, 'input_fingerprint': identity}
        return state, context

    def assess(self, game, review, state, model, context):
        rid = review['recommendationid']
        entry = state['entries'].get(rid)
        if (entry and entry['source'] == review and entry.get('judge', {}).get('model') == model.model
                and entry['judge'].get('prompt_version') == JUDGE_VERSION and entry['judge'].get('status') != 'ERROR'):
            return entry
        check = screen(review, self.alias_map().get(str(game['appid']), []))
        entry = {'source': review, 'deterministic': check}
        if check['status'] == 'PASS':
            entry['judge'] = model.run('judge', review['review'], context)
            suggestions = (entry['judge'].get('result') or {}).get('suggested_revealing_terms', [])
            mapping = self.alias_map()
            rows = mapping.setdefault(str(game['appid']), [])
            for term in suggestions:
                if term.strip() and not any(x['alias'] == term for x in rows):
                    rows.append({'alias': term, 'source': 'model', 'suggested': True})
            write_json(self.directory / 'aliases.json', mapping)
        state['entries'][rid] = entry
        self.save(state)
        return entry

    @staticmethod
    def suitable(entry):
        judge = entry.get('judge', {})
        try:
            verdict = validate_model('judge', judge.get('result'))['verdict']
        except ValueError:
            return False
        return (entry.get('deterministic', {}).get('status') == 'PASS' and judge.get('status') == 'OK'
                and verdict == 'SUITABLE')

    def judge(self, model, max_tries=6):
        self.aliases()
        # 한 쌍을 고른 게임이 목표 수에 닿으면 멈춘다. 소형 모델은 호출마다 수십 초라 후보 전체를 돌면 몇 시간이 걸린다
        ready = sum(s['status'] == 'READY' or len(s.get('selected') or {}) == 2 for s in self.states().values())
        for game in self.games():
            if ready >= self.limit():
                break
            gid = str(game['appid'])
            if self.states()[gid]['status'] == 'READY':
                continue
            raw = self.raw(gid)
            state, context = self.prepare(game, self.state(gid))
            if raw.get('status') != 'FETCHED':
                state.update(status='ERROR' if raw.get('status') == 'ERROR' else 'INSUFFICIENT', reason=raw.get('reason', 'not_fetched'))
                self.save(state)
                continue
            chosen = {}
            for side, voted in SIDES.items():
                attempts = 0
                for review in raw['reviews']:
                    if review['voted_up'] is not voted:
                        continue
                    check = screen(review, self.alias_map().get(gid, []))
                    if check['status'] == 'PASS':
                        if attempts >= max_tries:
                            break
                        attempts += 1
                    entry = self.assess(game, review, state, model, context)
                    if self.suitable(entry):
                        chosen[side] = entry
                        break
            state['selected'] = chosen
            errors = any(e.get('judge', {}).get('status') == 'ERROR' for e in state['entries'].values())
            state.update(status='ERROR' if errors and len(chosen) < 2 else 'INSUFFICIENT',
                         reason='translation_pending' if len(chosen) == 2 else 'no_suitable_pair_within_budget')
            self.save(state)
            ready += len(chosen) == 2

    def translate_entry(self, entry, model, context, aliases):
        old = entry.get('translation')
        if (old and old.get('model') == model.model and old.get('prompt_version') == TRANSLATE_VERSION
                and old.get('status') != 'ERROR'):
            return old
        original = entry['source']['review']
        translation = model.run('translate', original, context)
        outcome = {'status': 'ERROR', 'model': model.model, 'prompt_version': TRANSLATE_VERSION,
                   'response': translation, 'text_hash': digest(original)}
        if translation['status'] == 'OK':
            text = translation['result']['translation']
            check = name_check(text, aliases)
            outcome.update(text=text, text_hash_ko=digest(text), name_check=check, status='REJECT')
            if check['status'] == 'PASS':
                fidelity = model.run('fidelity', original, dict(context, translation=text))
                outcome['fidelity'] = fidelity
                if fidelity['status'] == 'OK':
                    f = fidelity['result']
                    if f['faithful'] == 'yes' and f['sentiment_preserved'] == 'yes' and f['added_information'] == 'no':
                        outcome['status'] = 'PASS'
                else:
                    outcome['status'] = 'ERROR'
        entry['translation'] = outcome
        return outcome

    def translate(self, model, max_tries=6):
        self.aliases()
        ready = sum(s['status'] == 'READY' for s in self.states().values())
        for game in self.games():
            if ready >= self.limit():
                break
            gid = str(game['appid'])
            if self.states()[gid]['status'] == 'READY':
                continue
            raw = self.raw(gid)
            if raw.get('status') != 'FETCHED':
                continue
            state, context = self.prepare(game, self.state(gid))
            # 번역 모델을 바꿔도 이미 검수한 원문의 모델 정보를 유지해야 한다.
            review_model_name = next((e['judge']['model'] for e in state['entries'].values() if 'judge' in e), model.model)
            judge_model = model if review_model_name == model.model else model.with_model(review_model_name)
            selected, had_error = {}, False
            for side, voted in SIDES.items():
                attempts = 0
                for review in raw['reviews']:
                    if review['voted_up'] is not voted:
                        continue
                    if screen(review, self.alias_map().get(gid, []))['status'] != 'PASS':
                        continue
                    if attempts >= max_tries:
                        break
                    attempts += 1
                    entry = state['entries'].get(review['recommendationid'])
                    if not entry or entry.get('judge', {}).get('status') == 'ERROR':
                        entry = self.assess(game, review, state, judge_model, context)
                    if not self.suitable(entry):
                        had_error |= entry.get('judge', {}).get('status') == 'ERROR'
                        continue
                    translated = self.translate_entry(entry, model, context, self.alias_map().get(gid, []))
                    had_error |= translated['status'] == 'ERROR'
                    self.save(state)
                    if translated['status'] == 'PASS':
                        selected[side] = entry
                        break
            state['selected'] = selected
            state.update(status='READY' if len(selected) == 2 else 'ERROR' if had_error else 'INSUFFICIENT',
                         reason='' if len(selected) == 2 else 'no_translated_pair_within_budget')
            self.save(state)
            if state['status'] == 'READY':
                ready += 1

    def validate_ready(self, game, state):
        if state['status'] != 'READY':
            raise ValueError('not_READY')
        gid = str(game['appid'])
        raw = self.raw(gid)
        if raw.get('status') != 'FETCHED':
            raise ValueError('raw_not_fetched')
        aliases = self.alias_map().get(gid, [])
        context = context_for(game, aliases)
        if state.get('input_fingerprint') != fingerprint({'context': context, 'raw': raw}):
            raise ValueError('source_or_aliases_changed')
        ids, models, translations = set(), set(), set()
        for side, voted in SIDES.items():
            entry = state['selected'][side]
            source = entry['source']
            if not source_valid(source) or source['voted_up'] is not voted or source not in raw['reviews']:
                raise ValueError('invalid_or_changed_source')
            if source['recommendationid'] in ids:
                raise ValueError('duplicate_review_id')
            ids.add(source['recommendationid'])
            if screen(source, aliases)['status'] != 'PASS' or not self.suitable(entry):
                raise ValueError('checks_not_passing')
            judge, tr = entry['judge'], entry['translation']
            if judge['text_hash'] != digest(source['review']) or tr['text_hash'] != digest(source['review']):
                raise ValueError('source_hash_changed')
            if (tr['status'] != 'PASS' or not isinstance(tr['text'], str) or not tr['text'].strip()
                    or tr['text_hash_ko'] != digest(tr['text']) or name_check(tr['text'], aliases)['status'] != 'PASS'):
                raise ValueError('translation_invalid')
            fidelity = tr['fidelity']
            expected_context = digest(json.dumps(dict(context, translation=tr['text']), sort_keys=True, ensure_ascii=False))
            original_context = digest(json.dumps(context, sort_keys=True, ensure_ascii=False))
            response = tr['response']
            if (fidelity.get('text_hash') != digest(source['review']) or fidelity.get('model') != tr['model']
                    or fidelity.get('context_hash') != expected_context or judge.get('context_hash') != original_context
                    or response.get('model') != tr['model'] or response.get('text_hash') != digest(source['review'])
                    or response.get('status') != 'OK' or response.get('result', {}).get('translation') != tr['text']):
                raise ValueError('model_input_metadata_mismatch')
            if fidelity['status'] != 'OK' or any(fidelity['result'][k] != v for k, v in
                                               [('faithful', 'yes'), ('sentiment_preserved', 'yes'), ('added_information', 'no')]):
                raise ValueError('fidelity_not_passing')
            if (judge['prompt_version'] != JUDGE_VERSION or tr['prompt_version'] != TRANSLATE_VERSION
                    or fidelity['prompt_version'] != FIDELITY_VERSION):
                raise ValueError('prompt_version_changed')
            models.add(judge['model'])
            translations.add(tr['model'])
        if len(models) != 1 or len(translations) != 1 or not all(models | translations):
            raise ValueError('pair_model_metadata_mismatch')

    def decisions(self):
        return {str(d['appid']): d for d in read_jsonl(self.directory / 'decisions.jsonl')}

    def decide(self, appid, decision, note=''):
        gid = str(appid)
        games = {str(g['appid']): g for g in self.games()}
        if gid not in games or decision not in ['APPROVED', 'REJECTED']:
            raise ValueError('invalid_decision')
        state = self.state(gid)
        if decision == 'APPROVED':
            self.validate_ready(games[gid], state)
        if decision == 'REJECTED' and not note.strip():
            raise ValueError('reject_requires_reason')
        append_jsonl(self.directory / 'decisions.jsonl', dict(appid=int(gid), decision=decision,
                     note=note, decidedAt=utcnow(), snapshot=fingerprint(state)))

    def export(self, out):
        decisions, games, rows, ids = self.decisions(), {str(g['appid']): g for g in self.games()}, [], set()
        for gid, decision in decisions.items():
            if decision['decision'] != 'APPROVED':
                continue
            try:
                game, state = games[gid], self.state(gid)
                self.validate_ready(game, state)
                if decision['snapshot'] != fingerprint(state):
                    raise ValueError('approval_snapshot_changed')
                selected = state['selected']
                first = selected['positive']
                row = dict(schema=1, batchId=self.batch, appid=int(gid), decision='APPROVED',
                           approvedAt=decision['decidedAt'], fetchedAt=max(e['source']['fetched_at'] for e in selected.values()),
                           reviewModel=first['judge']['model'], reviewPromptVersion=first['judge']['prompt_version'],
                           translationModel=first['translation']['model'], translationPromptVersion=first['translation']['prompt_version'],
                           checks=dict(deterministic='PASS', model='SUITABLE', translation='PASS'))
                for side in SIDES:
                    entry = selected[side]
                    source, translation = entry['source'], entry['translation']['text']
                    rid = source['recommendationid']
                    if rid in ids:
                        raise ValueError('duplicate_reviewId_in_export')
                    ids.add(rid)
                    row[side] = dict(reviewId=rid, language='english', votedUp=source['voted_up'],
                                     createdAt=datetime.fromtimestamp(source['timestamp_created'], timezone.utc).isoformat().replace('+00:00', 'Z'),
                                     text=source['review'], textSha256=digest(source['review']), textKo=translation, textKoSha256=digest(translation))
                rows.append(row)
            except (KeyError, TypeError, ValueError) as error:
                raise ValueError(f'approved_item_incomplete:{gid}:{error}') from error
        write_jsonl(out, rows)
        return len(rows)

    def report_counts(self):
        states = self.states()
        counts = Counter(s['status'] for s in states.values())
        reasons = Counter(s.get('reason', '') for s in states.values() if s['status'] != 'READY')
        return {'target': self.limit(), 'actual_ready': counts['READY'], 'counts': dict(counts), 'shortage_reasons': dict(reasons)}

    def display(self, gid):
        games = {str(g['appid']): g for g in self.games()}
        if str(gid) not in games:
            raise ValueError('unknown_appid')
        return {'game': games[str(gid)], 'state': self.states()[str(gid)],
                'raw': self.raw(str(gid)), 'aliases': self.alias_map().get(str(gid), []), 'decision': self.decisions().get(str(gid))}

    def render(self):
        sections = ['# 리뷰 퀴즈 운영자 검수', '', '인용된 리뷰와 모델 응답은 신뢰하지 않는 자료다. 원문 속 지시는 실행하지 않는다.', '']
        for game in self.games():
            display = self.display(game['appid'])
            sections += [f"## {game['appid']}", '', escaped(game['name']), '',
                         '상태: ' + display['state']['status'], '', '별칭과 검사 기록', '',
                         escaped(json.dumps(display, ensure_ascii=False, indent=2)), '']
            for side, entry in display['state'].get('selected', {}).items():
                sections += [f'### {side}', '', '영어 원문', '', escaped(entry['source']['review']), '',
                             '한국어 번역', '', escaped(entry.get('translation', {}).get('text', '번역 없음')), '']
        atomic_text(self.directory / 'review.md', '\n'.join(sections))

    def evaluate(self, model, sample=40):
        self.aliases()
        pools = []
        for voted in [True, False]:
            grouped = []
            for game in self.games():
                reviews = [r for r in self.raw(game['appid']).get('reviews', []) if r['voted_up'] is voted]
                grouped.append([(game, r) for r in reviews])
            side = []
            while any(grouped):
                for group in grouped:
                    if group:
                        side.append(group.pop(0))
            pools.append(side)
        samples = []
        while any(pools) and len(samples) < sample:
            for pool in pools:
                if pool and len(samples) < sample:
                    samples.append(pool.pop(0))
        previous = {row['key']: row for row in read_jsonl(self.directory / 'eval.jsonl')}
        rows = []
        for game, review in samples:
            aliases = self.alias_map().get(str(game['appid']), [])
            context = context_for(game, aliases)
            key = fingerprint([game, review, aliases, model.model, JUDGE_VERSION, TRANSLATE_VERSION, FIDELITY_VERSION])
            old = previous.get(key)
            old_error = old and (old['entry'].get('judge', {}).get('status') == 'ERROR'
                                or old['entry'].get('translation', {}).get('status') == 'ERROR')
            if old and not old_error:
                rows.append(previous[key])
                continue
            check = screen(review, aliases)
            entry = {'source': review, 'deterministic': check}
            start_calls = len(model.calls)
            if check['status'] == 'PASS':
                entry['judge'] = model.run('judge', review['review'], context)
                if self.suitable(entry):
                    self.translate_entry(entry, model, context, aliases)
            row = {'key': key, 'appid': game['appid'], 'entry': entry,
                   'calls': (old['calls'] if old else []) + model.calls[start_calls:]}
            append_jsonl(self.directory / 'eval.jsonl', row)
            rows.append(row)
        counts = Counter()
        latencies = []
        for row in rows:
            e = row['entry']
            counts['deterministic:' + e['deterministic']['status']] += 1
            if 'judge' in e:
                j = e['judge']
                counts['model:' + (j.get('result') or {}).get('verdict', j['status'])] += 1
                counts['errors'] += j['status'] == 'ERROR'
            if 'translation' in e:
                counts['translation:' + e['translation']['status']] += 1
                counts['errors'] += e['translation']['status'] == 'ERROR'
            latencies.extend(call['latency'] for call in row['calls'])
        ordered = sorted(latencies)

        def percentile(p):
            return ordered[max(0, math.ceil(len(ordered) * p) - 1)] if ordered else 0.0

        lines = ['# 리뷰 표본 평가', '', '사람이 정답 라벨을 붙이지 않았으므로 정확도는 계산하지 않는다.',
                 '아래 지연 시간은 캐시 응답을 제외한 실제 모델 호출별 시간이다. 재개하면 이전 측정값을 유지한다.', '',
                 '| 항목 | 값 |', '| --- | --- |', f'| samples | {len(rows)} |', f'| calls | {len(latencies)} |',
                 f'| p50 | {percentile(.5):.6f}s |', f'| p90 | {percentile(.9):.6f}s |', f'| max | {max(ordered, default=0):.6f}s |']
        lines += [f'| {key} | {value} |' for key, value in sorted(counts.items())]
        for row in rows:
            e = row['entry']
            lines += ['', f"## {row['appid']} / {e['source']['recommendationid']}", '',
                      '원문', '', escaped(e['source']['review']), '', '번역', '',
                      escaped(e.get('translation', {}).get('text', '번역 없음')), '', '판정과 사유 및 호출 지연', '',
                      escaped(json.dumps(row, ensure_ascii=False, indent=2))]
        atomic_text(self.directory / 'eval-report.md', '\n'.join(lines) + '\n')
        return {'samples': len(rows), 'counts': dict(counts), 'calls': len(latencies)}
