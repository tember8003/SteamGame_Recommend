import unittest

from review_quiz.screen import aliases_for, name_check, normalize, screen


GOOD = ('The exploration rewards careful planning and the combat gives every encounter a different rhythm. '
        'I enjoyed learning how the movement and equipment fit together over several evenings.')


def source(text=GOOD, **kw):
    return dict(recommendationid='123', language='english', voted_up=True,
                timestamp_created=1700000000, review=text, fetched_at='2026-12-11T09:00:00Z', **kw)


class ScreenTests(unittest.TestCase):
    def test_normalize(self):
        self.assertEqual(normalize('[b]ＴＯＭＢ[/b]—Raider\n [spoiler]great[/spoiler]'), 'tomb raider great')

    def test_markup_url_target_not_content(self):
        self.assertEqual(normalize('[url=https://example.org]Tomb Raider[/url]'), 'tomb raider')

    def test_multiword_boundaries(self):
        self.assertEqual(name_check('tomb-RAIDER is fun', ['Tomb Raider'])['status'], 'REJECT')
        self.assertEqual(name_check('tomb raiders', ['Tomb Raider'])['status'], 'PASS')

    def test_width_name(self):
        self.assertEqual(name_check('Ｔｏｍｂ　Ｒａｉｄｅｒ', ['Tomb Raider'])['status'], 'REJECT')

    def test_korean_particle(self):
        self.assertEqual(name_check('툼레이더는 즐겁다', ['툼 레이더'])['status'], 'REJECT')

    def test_short_exact(self):
        for alias in ['Rust', 'Prey', 'Portal']:
            with self.subTest(alias=alias):
                self.assertEqual(name_check(alias + ' feels familiar', [alias])['status'], 'REJECT')

    def test_derived_series_acronym_and_prefix(self):
        def names(*args):
            return {x['alias'] for x in aliases_for(*args) if x.get('kind') != 'hint'}
        self.assertTrue({'Dota'} <= names('Dota 2'))
        self.assertTrue({'Counter-Strike', 'CS2'} <= names('Counter-Strike 2'))
        self.assertTrue({'Red Dead Redemption', 'RDR2', 'RDR'} <= names('Red Dead Redemption 2'))
        self.assertTrue({'TF2'} <= names('Team Fortress 2'))
        self.assertTrue({'PUBG'} <= names('PUBG: BATTLEGROUNDS'))
        self.assertTrue({'Grand Theft Auto', 'GTA'} <= names('Grand Theft Auto V'))
        # 숫자 없는 두 글자 약칭은 일반 단어와 겹쳐 만들지 않는다
        self.assertNotIn('SV', names('Stardew Valley'))
        self.assertNotIn('GM', names("Garry's Mod"))

    def test_acronym_and_series_in_review(self):
        aliases = aliases_for('Red Dead Redemption 2')
        self.assertEqual(name_check('RDR2 has the best horses', aliases)['status'], 'REJECT')
        self.assertEqual(name_check('the first Red Dead Redemption was better', aliases)['status'], 'REJECT')
        self.assertEqual(name_check('rdr2 has the best horses', aliases)['status'], 'NEEDS_REVIEW')
        self.assertEqual(name_check('Dota is a hard game to learn', aliases_for('Dota 2'))['status'], 'REJECT')

    def test_developer_hint_needs_review_not_reject(self):
        aliases = aliases_for('Red Dead Redemption 2', '', 'Rockstar Games', 'Rockstar Games')
        self.assertIn({'alias': 'Rockstar', 'source': 'games.developer', 'kind': 'hint'}, aliases)
        self.assertEqual(name_check('Rockstar outdid themselves with this world', aliases)['status'], 'NEEDS_REVIEW')
        self.assertEqual(name_check('A slow western with great horses', aliases)['status'], 'PASS')
        hints = [x['alias'] for x in aliases_for('PUBG: BATTLEGROUNDS', '', 'KRAFTON, Inc.', 'KRAFTON, Inc.')
                 if x.get('kind') == 'hint']
        self.assertEqual(hints, ['KRAFTON'])
        self.assertEqual(screen(source(GOOD + ' Valve keeps it alive.'),
                               aliases_for('Team Fortress 2', '', 'Valve', 'Valve'))['status'], 'NEEDS_REVIEW')

    def test_short_case_insensitive(self):
        self.assertEqual(name_check('they prey on weaker enemies', ['Prey'])['status'], 'NEEDS_REVIEW')
        self.assertEqual(name_check('rust covers the floor', ['Rust'])['status'], 'NEEDS_REVIEW')

    def test_short_no_substring(self):
        self.assertEqual(name_check('trust is frustrating', ['Rust'])['status'], 'PASS')

    def test_alias_derivation(self):
        a = aliases_for('Tomb Raider™: Definitive Edition', '툼 레이더: 결정판')
        names = {x['alias'] for x in a}
        self.assertIn('Tomb Raider', names)
        self.assertIn('툼 레이더', names)
        self.assertEqual(name_check(GOOD + ' Tomb Raider', a)['status'], 'REJECT')

    def test_suggestions_not_confirmed(self):
        self.assertEqual(name_check('Lara Croft', [{'alias': 'Lara Croft', 'suggested': True}])['status'], 'PASS')

    def test_good_sarcasm(self):
        self.assertEqual(screen(source(GOOD + ' Oh wonderful, another ambush just when I thought I was safe.'), [])['status'], 'PASS')

    def test_quality(self):
        for text in ['short', 'a' * 100, GOOD + ' http://example.org', GOOD + ' www.example.org',
                     GOOD + ' steamcommunity.com/test', GOOD + ' example.com/test',
                     '+-*/\\\n' * 35, GOOD.upper(), '가나다라마바사 아자차카타파하 ' * 15,
                     GOOD + '\n' * 25, GOOD * 12, 'nice ' * 30]:
            with self.subTest(text=text[:25]):
                self.assertEqual(screen(source(text), [])['status'], 'REJECT')

    def test_incomplete_needs_review(self):
        self.assertEqual(screen(source(GOOD + ' ...'), [])['status'], 'NEEDS_REVIEW')

    def test_missing_source(self):
        for field in source():
            value = source()
            del value[field]
            with self.subTest(field=field):
                self.assertEqual(screen(value, [])['status'], 'REJECT')


if __name__ == '__main__':
    unittest.main()
