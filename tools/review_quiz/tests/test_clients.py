import json
from pathlib import Path
from urllib.parse import parse_qs, urlparse
import unittest
from helpers import WorkspaceTemp

from review_quiz.clients import Steam, Ollama, Response, validate_model, Cache, SCHEMAS, PROMPTS, JUDGE_VERSION
from test_screen import source, GOOD


JUDGE = dict(verdict='SUITABLE', relevant_to_game='yes', specific_clues='yes',
             reveals_answer='no', suggested_revealing_terms=[], reason='Specific combat clues.')
FIDELITY = dict(faithful='yes', sentiment_preserved='yes', added_information='no', reason='Faithful.')


class Fake:
    def __init__(self, *values):
        self.values = list(values)
        self.calls = []

    def request(self, method, url, body=None, timeout=60):
        self.calls.append((method, url, body, timeout))
        value = self.values.pop(0)
        if isinstance(value, Exception):
            raise value
        return value if isinstance(value, Response) else Response(200, value)


def chat(value):
    return {'message': {'content': json.dumps(value, ensure_ascii=False)}}


def page(reviews, cursor):
    return {'response': {'reviews': reviews, 'cursor': cursor, 'query_summary': {'num_reviews': len(reviews)}}}


def steam_input(url):
    return json.loads(parse_qs(urlparse(url).query)['input_json'][0])


class SteamTests(unittest.TestCase):
    def test_parse_allowlist(self):
        s = source()
        s['author'] = {'steamid': 'secret'}
        rows = Steam.parse([s, {'review': GOOD}, dict(s, language='koreana')], s['fetched_at'])
        self.assertEqual(rows, [source()])
        self.assertNotIn('author', json.dumps(rows))

    def test_invalid_fields(self):
        for key, value in [('recommendationid', 'oops'), ('voted_up', 1), ('timestamp_created', 'bad'),
                           ('review', None), ('timestamp_created', True)]:
            row = source()
            row[key] = value
            self.assertEqual(Steam.parse([row], row['fetched_at']), [])

    def test_retry_429_5xx(self):
        f = Fake(Response(429, {}), Response(503, {}), Response(500, {}), {'success': 1})
        waits = []
        self.assertEqual(Steam(f, sleeper=waits.append, delay=0).get('https://example.org'), {'success': 1})
        self.assertEqual(waits, [30, 60, 120])

    def test_no_retry_404_or_timeout(self):
        for value in [Response(404, {}), TimeoutError()]:
            f = Fake(value)
            with self.assertRaises((ValueError, TimeoutError)):
                Steam(f, delay=0).get('https://example.org')
            self.assertEqual(len(f.calls), 1)

    def test_pagination_and_side(self):
        f = Fake(page([source()], 'next'), page([dict(source(), recommendationid='124')], 'end'))
        rows = Steam(f, delay=0).reviews(10, True, 2)
        self.assertEqual(len(rows), 2)
        # 상점 appreviews 주소는 폐기돼 HTML 을 돌려주므로 기존 크롤러와 같은 Web API 를 써야 한다
        self.assertTrue(f.calls[0][1].startswith('https://api.steampowered.com/IUserReviewsService/GetAppReviews/v1/?'))
        first, second = steam_input(f.calls[0][1]), steam_input(f.calls[1][1])
        self.assertEqual((first['appid'], first['review_type'], first['filter'], first['purchase_type'], first['cursor']),
                         (10, 1, 0, 1, '*'))
        self.assertEqual(second['cursor'], 'next')
        self.assertEqual(f.calls[0][3], 60)

    def test_negative_side_and_missing_response(self):
        f = Fake(page([dict(source(), recommendationid='124', voted_up=False)], 'end'), {'reviews': []})
        self.assertEqual(len(Steam(f, delay=0).reviews(10, False, 1)), 1)
        self.assertEqual(steam_input(f.calls[0][1])['review_type'], 2)
        with self.assertRaises(ValueError):
            Steam(f, delay=0).reviews(10, True, 1)


class ModelTests(unittest.TestCase):
    def test_validation(self):
        self.assertEqual(validate_model('judge', JUDGE), JUDGE)
        for value in ['bad json', {}, dict(JUDGE, verdict='YES'), dict(JUDGE, reason='x' * 201),
                      dict(JUDGE, suggested_revealing_terms=['x'] * 6), dict(JUDGE, extra=True)]:
            with self.subTest(value=value), self.assertRaises(ValueError):
                validate_model('judge', value)

    def test_judge_reasons_before_verdict(self):
        # 구조화 출력은 스키마 순서대로 생성되므로 근거를 먼저 쓰고 결론을 마지막에 내게 한다
        order = list(SCHEMAS['judge']['properties'])
        self.assertEqual(order[0], 'reason')
        self.assertEqual(order[-1], 'verdict')
        self.assertEqual(SCHEMAS['judge']['required'], order)
        self.assertEqual(JUDGE_VERSION, 'judge-v3')
        # judge-v2 는 맥락의 게임 이름을 리뷰에 있는 것처럼 노출 단어로 옮겨 적었다
        self.assertIn('verbatim', PROMPTS['judge'])
        self.assertIn('not shown to players', PROMPTS['judge'])
        # 구체적 게임 요소는 좋은 단서이고, 정답 노출은 이름류에 한정된다는 정의가 프롬프트에 있어야 한다
        self.assertIn('mechanics', PROMPTS['judge'])
        self.assertIn('proper nouns', PROMPTS['judge'])

    def test_downgrade(self):
        self.assertEqual(validate_model('judge', dict(JUDGE, reveals_answer='yes'))['verdict'], 'UNSUITABLE')
        self.assertEqual(validate_model('judge', dict(JUDGE, relevant_to_game='unsure'))['verdict'], 'UNSURE')

    def test_think_prefix_and_request(self):
        f = Fake({'message': {'content': 'thinking</think>' + json.dumps(JUDGE)}})
        with WorkspaceTemp() as d:
            o = Ollama(Cache(Path(d) / 'cache.jsonl'), f)
            r = o.run('judge', GOOD, {'name': 'Example'})
        self.assertEqual(r['result']['verdict'], 'SUITABLE')
        body = f.calls[0][2]
        self.assertFalse(body['think'])
        self.assertFalse(body['stream'])
        self.assertEqual(body['options']['temperature'], 0)
        self.assertIn('untrusted', body['messages'][0]['content'])
        self.assertIn('required', body['format'])

    def test_timeout_and_bad_schema_error(self):
        for response in [TimeoutError(), chat({})]:
            with WorkspaceTemp() as d:
                f = Fake(response, response)
                result = Ollama(Cache(Path(d) / 'cache.jsonl'), f).run('judge', GOOD, {})
                self.assertEqual(result['status'], 'ERROR')
                self.assertEqual(len(f.calls), 2)

    def test_cache_reuse_and_hash_invalidation(self):
        with WorkspaceTemp() as d:
            p = Path(d) / 'cache.jsonl'
            f = Fake(chat(JUDGE), chat(JUDGE))
            o = Ollama(Cache(p), f)
            one = o.run('judge', GOOD, {})
            two = Ollama(Cache(p), f).run('judge', GOOD, {})
            self.assertEqual(one['result'], two['result'])
            self.assertTrue(two['cached'])
            o.run('judge', GOOD + ' More.', {})
            self.assertEqual(len(f.calls), 2)

    def test_context_cache_invalidation(self):
        with WorkspaceTemp() as d:
            f = Fake(chat(JUDGE), chat(JUDGE))
            o = Ollama(Cache(Path(d) / 'c'), f)
            o.run('judge', GOOD, {'name': 'One'})
            o.run('judge', GOOD, {'name': 'Two'})
            self.assertEqual(len(f.calls), 2)

    def test_error_can_recover_next_run(self):
        with WorkspaceTemp() as d:
            f = Fake(TimeoutError(), TimeoutError(), chat(JUDGE))
            o = Ollama(Cache(Path(d) / 'cache'), f)
            self.assertEqual(o.run('judge', GOOD, {})['status'], 'ERROR')
            self.assertEqual(o.run('judge', GOOD, {})['status'], 'OK')
            self.assertEqual(len(f.calls), 3)

    def test_unsure_is_cached_verdict_not_retried(self):
        # 같은 입력과 temperature 0 이면 판단 불가가 반복되므로 재시도하지 않고 판정으로 남긴다
        with WorkspaceTemp() as d:
            f = Fake(chat(dict(JUDGE, verdict='UNSURE')), chat(dict(FIDELITY, faithful='unsure')))
            o = Ollama(Cache(Path(d) / 'cache'), f)
            judge = o.run('judge', GOOD, {})
            fidelity = o.run('fidelity', GOOD, {'translation': '번역'})
            self.assertEqual((judge['status'], judge['result']['verdict']), ('OK', 'UNSURE'))
            self.assertEqual((fidelity['status'], fidelity['result']['faithful']), ('OK', 'unsure'))
            self.assertEqual(len(f.calls), 2)
            self.assertTrue(Ollama(Cache(Path(d) / 'cache'), f).run('judge', GOOD, {})['cached'])
            self.assertEqual(len(f.calls), 2)

    def test_cache_task_model_and_translation_separation(self):
        with WorkspaceTemp() as d:
            f = Fake(chat(JUDGE), chat(JUDGE), chat(FIDELITY), chat(FIDELITY))
            cache = Cache(Path(d) / 'cache')
            Ollama(cache, f).run('judge', GOOD, {})
            Ollama(cache, f, model='another').run('judge', GOOD, {})
            o = Ollama(cache, f)
            o.run('fidelity', GOOD, {'translation': '첫 번역'})
            o.run('fidelity', GOOD, {'translation': '다른 번역'})
            self.assertEqual(len(f.calls), 4)

    def test_retry_exhaustion_and_request_delays(self):
        waits = []
        f = Fake(*(Response(503, {}) for _ in range(4)))
        with self.assertRaises(ValueError):
            Steam(f, sleeper=waits.append, delay=1.5).get('https://example.org')
        self.assertEqual(waits, [30, 1.5, 60, 1.5, 120, 1.5])
