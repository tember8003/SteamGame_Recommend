import contextlib
import hashlib
import io
import json
from pathlib import Path
from types import SimpleNamespace
import unittest
from helpers import WorkspaceTemp

from review_quiz.pipeline import Pipeline, candidate_sql
from review_quiz.cli import main
from review_quiz.storage import write_json, write_jsonl, read_json, read_jsonl
from review_quiz.clients import Steam, Ollama, Cache
from test_clients import Fake, chat, page, steam_input, JUDGE, FIDELITY
from test_screen import source, GOOD


KO = '탐험에는 세심한 계획이 필요하고 전투마다 서로 다른 흐름을 느낄 수 있다. 이동과 장비를 함께 활용하는 법을 익히는 과정이 즐거웠다.'


class PipelineTests(unittest.TestCase):
    def setUp(self):
        self.temp = WorkspaceTemp()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.p = Pipeline(self.root, 'rq-test')
        self.game = dict(appid=10, name='Example Adventure', description='Exploration', tags=['Action'], total_reviews=5000)
        write_json(self.p.directory / 'config.json', {'limit': 1})
        write_jsonl(self.p.directory / 'candidates.jsonl', [self.game])
        self.raw = dict(appid=10, korean_name='예제 모험', reviews=[source(), dict(source(), recommendationid='124', voted_up=False,
                        review=GOOD + ' However, the constant crashes made finishing it frustrating.')], status='FETCHED')
        write_json(self.p.directory / 'raw/10.json', self.raw)
        self.p.aliases()

    def model(self, *values):
        self.fake = Fake(*(chat(x) for x in values))
        return Ollama(Cache(self.root / 'cache.jsonl'), self.fake)

    def ready(self):
        self.p.judge(self.model(JUDGE, JUDGE))
        self.p.translate(self.model({'translation': KO}, FIDELITY, {'translation': KO}, FIDELITY))

    def test_sql_schema_and_reserves(self):
        sql = candidate_sql(100, 3500)
        for text in ['game_tags', 'gt.game_id = g.id', 'JOIN reviews', 'total_reviews >= 3500', 'LIMIT 300', 'image_url']:
            self.assertIn(text, sql)

    def test_candidates_json_aggregate_escaping_and_resume(self):
        p = Pipeline(self.root, 'rq-candidates')
        game = dict(self.game, name='A "Quoted" Game', description='Line one\nLine two with \\ slash')
        calls = []

        def runner(args, **kwargs):
            calls.append(args)
            self.assertFalse(kwargs['shell'])
            self.assertIn('json_agg', args[-1])
            self.assertNotIn('TO STDOUT', args[-1])
            return SimpleNamespace(stdout=json.dumps([game]))

        self.assertEqual(p.candidates(runner=runner), 1)
        self.assertEqual(p.games(), [game])
        self.assertEqual(p.candidates(runner=runner), 1)
        self.assertEqual(len(calls), 1)

    def test_error_judgment_recovers(self):
        self.p.judge(Ollama(Cache(self.root / 'cache.jsonl'), Fake(*([TimeoutError()] * 4))))
        self.assertEqual(self.p.states()['10']['status'], 'ERROR')
        self.p.judge(self.model(JUDGE, JUDGE))
        state = self.p.states()['10']
        self.assertEqual(len(state['selected']), 2)

    def test_error_translation_recovers(self):
        self.p.judge(self.model(JUDGE, JUDGE))
        self.p.translate(self.model({}, {}, {'translation': KO}, FIDELITY))
        self.assertEqual(self.p.states()['10']['status'], 'ERROR')
        self.p.translate(self.model({'translation': KO}, FIDELITY))
        self.assertEqual(self.p.states()['10']['status'], 'READY')

    def test_resume_after_positive_translation_checkpoint(self):
        self.p.judge(self.model(JUDGE, JUDGE))
        state = self.p.state('10')
        entry = state['entries']['123']
        from review_quiz.pipeline import context_for
        context = context_for(self.game, self.p.alias_map()['10'])
        self.p.translate_entry(entry, self.model({'translation': KO}, FIDELITY), context, self.p.alias_map()['10'])
        self.p.save(state)
        self.p.translate(self.model({'translation': KO}, FIDELITY))
        self.assertEqual(self.p.states()['10']['status'], 'READY')
        self.assertEqual(len(self.fake.calls), 2)

    def test_fidelity_failure_next_review_without_rewriting(self):
        self.raw['reviews'].insert(1, dict(source(), recommendationid='125', review=GOOD + ' The finale changed the pace.'))
        write_json(self.p.directory / 'raw/10.json', self.raw)
        self.p.judge(self.model(JUDGE, JUDGE))
        self.p.translate(self.model({'translation': KO}, dict(FIDELITY, faithful='no'), JUDGE,
                                   {'translation': KO}, FIDELITY, {'translation': KO}, FIDELITY))
        state = self.p.states()['10']
        self.assertEqual(state['status'], 'READY')
        self.assertEqual(state['selected']['positive']['source']['recommendationid'], '125')
        self.assertEqual(state['entries']['123']['source']['review'], GOOD)

    def test_fetch_game_error_and_partial_resume(self):
        (self.p.directory / 'raw/10.json').unlink()
        f = Fake(page([source()], 'done'), page([dict(source(), recommendationid='124', voted_up=False)], 'done'),
                 TimeoutError())
        self.p.fetch(Steam(f, delay=0), per_side=1)
        self.assertEqual(self.p.raw('10')['status'], 'ERROR')
        recovered = Fake({'10': {'success': True, 'data': {'name': '예제 모험'}}})
        self.p.fetch(Steam(recovered, delay=0), per_side=1)
        self.assertEqual(self.p.raw('10')['status'], 'FETCHED')
        self.assertEqual(len(recovered.calls), 1)

    def test_fetch_interrupted_in_progress_side_resume(self):
        write_json(self.p.directory / 'raw/10.json', {'appid': 10, 'status': 'FETCHING',
                   'reviews': [source()], 'completed_sides': ['positive']})
        f = Fake(page([dict(source(), recommendationid='124', voted_up=False)], 'done'),
                 {'10': {'success': True, 'data': {'name': '예제 모험'}}})
        self.p.fetch(Steam(f, delay=0), per_side=1)
        self.assertEqual(self.p.raw('10')['status'], 'FETCHED')
        self.assertEqual(steam_input(f.calls[0][1])['review_type'], 2)

    def test_source_timestamp_must_be_utc_z(self):
        self.ready()
        self.raw['reviews'][0]['fetched_at'] = '2026-12-11T18:00:00+09:00'
        from review_quiz.screen import source_valid
        self.assertFalse(source_valid(self.raw['reviews'][0]))

    def test_show_includes_original_raw_even_before_judging(self):
        display = self.p.display('10')
        self.assertEqual(display['raw']['reviews'][0]['review'], GOOD)

    def test_limit_stops_further_translation(self):
        self.ready()
        other = dict(self.game, appid=11)
        write_jsonl(self.p.directory / 'candidates.jsonl', [self.game, other])
        write_json(self.p.directory / 'raw/11.json', dict(self.raw, appid=11))
        self.p.translate(self.model())
        self.assertEqual(self.fake.calls, [])
        self.assertEqual(self.p.state('11')['reason'], 'not_judged')

    def test_translation_hash_change_invalidates_decision(self):
        self.ready()
        self.p.decide('10', 'APPROVED')
        state = self.p.state('10')
        state['selected']['positive']['translation']['text'] += ' 추가 정보.'
        write_json(self.p.directory / 'states/10.json', state)
        with self.assertRaises(ValueError):
            self.p.export(self.root / 'out')

    def test_eval_resume_and_does_not_approve(self):
        self.p.evaluate(self.model(JUDGE, {'translation': KO}, FIDELITY, JUDGE, {'translation': KO}, FIDELITY), 2)
        first = (self.p.directory / 'eval-report.md').read_text(encoding='utf8')
        self.p.evaluate(self.model(), 2)
        self.assertEqual((self.p.directory / 'eval-report.md').read_text(encoding='utf8'), first)
        self.assertEqual(self.fake.calls, [])

    def test_eval_error_recovers_and_preserves_latency_history(self):
        self.p.evaluate(self.model({}, {}), 1)
        self.p.evaluate(self.model(JUDGE, {'translation': KO}, FIDELITY), 1)
        rows = read_jsonl(self.p.directory / 'eval.jsonl')
        self.assertEqual(rows[-1]['entry']['translation']['status'], 'PASS')
        self.assertEqual(len(rows[-1]['calls']), 5)

    def test_fidelity_metadata_mismatch_prevents_approval(self):
        self.ready()
        state = self.p.state('10')
        fidelity = state['selected']['positive']['translation']['fidelity']
        fidelity.update(text_hash='0' * 64, model='different-model')
        write_json(self.p.directory / 'states/10.json', state)
        with self.assertRaises(ValueError):
            self.p.decide('10', 'APPROVED')

    def test_judge_inconsistent_fields_prevents_approval(self):
        self.ready()
        state = self.p.state('10')
        state['selected']['positive']['judge']['result']['reveals_answer'] = 'yes'
        write_json(self.p.directory / 'states/10.json', state)
        with self.assertRaises(ValueError):
            self.p.decide('10', 'APPROVED')

    def test_render_neutralizes_markdown_images(self):
        from review_quiz.pipeline import escaped
        self.assertNotIn('![tracker](//example.org/pixel)', escaped(GOOD + ' ![tracker](//example.org/pixel)'))

    def test_translation_model_can_differ_with_fallback(self):
        self.raw['reviews'].insert(1, dict(source(), recommendationid='125', review=GOOD + ' The finale changed the pace.'))
        write_json(self.p.directory / 'raw/10.json', self.raw)
        self.p.judge(self.model(JUDGE, JUDGE))
        model = self.model({'translation': '예제 모험'}, JUDGE, {'translation': KO}, FIDELITY,
                           {'translation': KO}, FIDELITY)
        model.model = 'translation-model'
        self.p.translate(model)
        state = self.p.states()['10']
        self.assertEqual(state['status'], 'READY')
        self.p.decide('10', 'APPROVED')
        self.p.export(self.root / 'out')
        row = read_jsonl(self.root / 'out')[0]
        self.assertEqual(row['reviewModel'], 'qwen3:4b')
        self.assertEqual(row['translationModel'], 'translation-model')

    def test_batch_validation(self):
        for b in ['../bad', 'UPPER', 'a', 'x' * 65]:
            with self.assertRaises(ValueError):
                Pipeline(self.root, b)

    def test_fetch_resume(self):
        f = Fake()
        self.p.fetch(Steam(f, delay=0))
        self.assertEqual(f.calls, [])

    def test_full_ready_and_resume(self):
        self.ready()
        self.assertEqual(self.p.states()['10']['status'], 'READY')
        f = self.model()
        self.p.judge(f)
        self.p.translate(f)
        self.assertEqual(self.fake.calls, [])

    def test_no_operator_no_export(self):
        self.ready()
        self.assertEqual(self.p.export(self.root / 'out.jsonl'), 0)
        self.assertEqual(read_jsonl(self.root / 'out.jsonl'), [])

    def test_exact_contract(self):
        self.ready()
        self.p.decide('10', 'APPROVED', 'checked')
        self.assertEqual(self.p.export(self.root / 'out'), 1)
        row = read_jsonl(self.root / 'out')[0]
        self.assertEqual(set(row), {'schema', 'batchId', 'appid', 'decision', 'approvedAt', 'fetchedAt', 'reviewModel',
                                   'reviewPromptVersion', 'translationModel', 'translationPromptVersion', 'checks', 'positive', 'negative'})
        self.assertEqual(row['checks'], dict(deterministic='PASS', model='SUITABLE', translation='PASS'))
        for side, voted in [('positive', True), ('negative', False)]:
            r = row[side]
            self.assertEqual(set(r), {'reviewId', 'language', 'votedUp', 'createdAt', 'text', 'textSha256', 'textKo', 'textKoSha256'})
            self.assertIs(r['votedUp'], voted)
            self.assertEqual(r['textSha256'], hashlib.sha256(r['text'].encode()).hexdigest())
            self.assertEqual(r['textKoSha256'], hashlib.sha256(r['textKo'].encode()).hexdigest())
            self.assertTrue(r['createdAt'].endswith('Z'))

    def test_changed_text_invalidates_approval(self):
        self.ready()
        self.p.decide('10', 'APPROVED')
        state = read_json(self.p.directory / 'states/10.json')
        state['selected']['positive']['source']['review'] += ' Changed.'
        write_json(self.p.directory / 'states/10.json', state)
        with self.assertRaises(ValueError):
            self.p.export(self.root / 'out')

    def test_changed_raw_invalidates_approval(self):
        self.ready()
        self.p.decide('10', 'APPROVED')
        self.raw['reviews'][0]['review'] += ' Changed.'
        write_json(self.p.directory / 'raw/10.json', self.raw)
        with self.assertRaises(ValueError):
            self.p.export(self.root / 'out')

    def test_approved_incomplete_refused_atomically(self):
        self.ready()
        self.p.decide('10', 'APPROVED')
        state = read_json(self.p.directory / 'states/10.json')
        del state['selected']['negative']['translation']
        write_json(self.p.directory / 'states/10.json', state)
        out = self.root / 'out'
        out.write_text('existing', encoding='utf8')
        with self.assertRaises(ValueError):
            self.p.export(out)
        self.assertEqual(out.read_text(encoding='utf8'), 'existing')

    def test_decisions_append_last_wins(self):
        self.ready()
        self.p.decide('10', 'APPROVED')
        self.p.decide('10', 'REJECTED', 'not clear')
        self.assertEqual(len(read_jsonl(self.p.directory / 'decisions.jsonl')), 2)
        self.assertEqual(self.p.export(self.root / 'out'), 0)

    def test_translation_name_caught(self):
        self.p.judge(self.model(JUDGE, JUDGE))
        self.p.translate(self.model({'translation': '툼 레이더는 재미있다.'}, FIDELITY,
                                   {'translation': KO}, FIDELITY))
        # 별칭 목록이 바뀌어도 승인 시점에 다시 검사해야 한다.
        self.p.aliases('10', '툼 레이더', 'manual: 확인')
        self.assertNotEqual(self.p.states()['10']['status'], 'READY')

    def test_translation_added_name_rejected_before_fidelity(self):
        self.p.judge(self.model(JUDGE, JUDGE))
        self.p.translate(self.model({'translation': '예제 모험은 재미있다.'}, {'translation': KO}, FIDELITY))
        self.assertNotEqual(self.p.states()['10']['status'], 'READY')

    def test_fallback_next_review(self):
        self.raw['reviews'].insert(1, dict(source(), recommendationid='125', review=GOOD + ' The final encounter was memorable.'))
        write_json(self.p.directory / 'raw/10.json', self.raw)
        self.p.judge(self.model(JUDGE, JUDGE))
        m = self.model({'translation': '예제모험을 즐겼다.'}, JUDGE, {'translation': KO}, FIDELITY,
                       {'translation': KO}, FIDELITY)
        self.p.translate(m)
        s = self.p.states()['10']
        self.assertEqual(s['status'], 'READY')
        self.assertEqual(s['selected']['positive']['source']['recommendationid'], '125')

    def test_unsure_never_ready(self):
        self.p.judge(self.model(dict(JUDGE, verdict='UNSURE'), dict(JUDGE, verdict='UNSURE')))
        self.assertEqual(self.p.states()['10']['status'], 'INSUFFICIENT')
        self.assertEqual(len(self.fake.calls), 2)
        self.p.judge(self.model())
        self.assertEqual(len(self.fake.calls), 0)
        self.assertEqual(self.p.states()['10']['status'], 'INSUFFICIENT')

    def test_judge_stops_when_enough_pairs_chosen(self):
        other = dict(self.game, appid=11, name='Second Title')
        write_jsonl(self.p.directory / 'candidates.jsonl', [self.game, other])
        write_json(self.p.directory / 'raw/11.json', dict(self.raw, appid=11))
        self.p.aliases()
        self.p.judge(self.model(JUDGE, JUDGE, JUDGE, JUDGE))
        self.assertEqual(len(self.fake.calls), 2)
        self.assertEqual(self.p.state('11')['entries'], {})

    def test_manual_alias_source_and_suggestions(self):
        self.p.aliases('10', 'Lara Croft', 'manual: operator checked')
        aliases = read_json(self.p.directory / 'aliases.json')['10']
        self.assertIn({'alias': 'Lara Croft', 'source': 'manual', 'note': 'operator checked'}, aliases)

    def test_render_show_and_pending(self):
        self.ready()
        self.p.render()
        text = (self.p.directory / 'review.md').read_text(encoding='utf8')
        self.assertIn(GOOD, text)
        self.assertIn(KO, text)
        with contextlib.redirect_stdout(io.StringIO()) as out:
            result = main(['review', '--data-dir', str(self.root), '--batch', 'rq-test', 'list', '--status', 'pending'])
        self.assertEqual(result, 0)
        self.assertIn('10', out.getvalue())

    def test_approve_all_requires_confirm(self):
        self.ready()
        with contextlib.redirect_stderr(io.StringIO()):
            self.assertNotEqual(main(['review', '--data-dir', str(self.root), '--batch', 'rq-test', 'approve-all-ready']), 0)
        self.assertFalse((self.p.directory / 'decisions.jsonl').exists())

    def test_eval_real_sources_and_latency_report(self):
        m = self.model(JUDGE, {'translation': KO}, FIDELITY, JUDGE, {'translation': KO}, FIDELITY)
        self.p.evaluate(m, 2)
        report = (self.p.directory / 'eval-report.md').read_text(encoding='utf8')
        for value in ['p50', 'p90', 'max', GOOD, KO, '정확도']:
            self.assertIn(value, report)
        self.assertFalse((self.p.directory / 'decisions.jsonl').exists())
