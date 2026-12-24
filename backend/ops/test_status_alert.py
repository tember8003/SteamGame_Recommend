import os
import tempfile
import unittest
from datetime import datetime, timedelta, timezone

import status_alert as sa


def status(warnings=(), rev="aaaaaaa1", started="2026-11-23T08:10:00Z", five_xx=0, recent=()):
    return {
        "server": {"revision": rev, "startedAt": started, "flywayVersion": "12"},
        "errors": {"counts": [{"status": 500, "errorCode": "INTERNAL", "count": five_xx}] if five_xx else [],
                   "recent": list(recent)},
        "collection": {"warnings": [{"code": c, "batchType": b} for c, b in warnings], "jobs": [], "data": {}},
    }


BASE = {"issues": [], "fetch_fails": 0, "revision": "aaaaaaa1", "started_at": "2026-11-23T08:10:00Z", "five_xx": 0}


class EvaluateTest(unittest.TestCase):

    def test_quiet_when_nothing_changes(self):
        lines, state = sa.evaluate(status(), None, 40, BASE)
        self.assertEqual(lines, [])
        self.assertEqual(state["issues"], [])

    def test_new_warning_is_sent_once(self):
        lines, state = sa.evaluate(status([("JOB_FAILED", "detail_rolling")]), None, 40, BASE)
        self.assertEqual(lines, ["[경고] 상세 수집 마지막 실행 실패"])
        again, _ = sa.evaluate(status([("JOB_FAILED", "detail_rolling")]), None, 40, state)
        self.assertEqual(again, [])

    def test_resolved_warning(self):
        prev = dict(BASE, issues=["JOB_STALE:embed_backfill"])
        lines, state = sa.evaluate(status(), None, 40, prev)
        self.assertEqual(lines, ["[해결] 임베딩 주기 초과"])
        self.assertEqual(state["issues"], [])

    def test_single_fetch_failure_is_not_alerted(self):
        lines, state = sa.evaluate(None, "UNREACHABLE", 40, BASE)
        self.assertEqual(lines, [])
        self.assertEqual(state["fetch_fails"], 1)
        lines, state = sa.evaluate(None, "UNREACHABLE", 40, state)
        self.assertEqual(lines, ["[경고] 상태 API 를 부르지 못함 (앱이나 Caddy 확인)"])
        lines, _ = sa.evaluate(status(), None, 40, state)
        self.assertEqual(lines, ["[해결] 상태 API 를 부르지 못함 (앱이나 Caddy 확인)"])

    def test_fetch_failure_keeps_backend_warnings(self):
        # 못 부른 동안 경고가 풀렸다고 잘못 알리지 않음
        prev = dict(BASE, issues=["JOB_FAILED:detail_rolling"])
        lines, state = sa.evaluate(None, "UNREACHABLE", 40, prev)
        self.assertEqual(lines, [])
        self.assertEqual(state["issues"], ["JOB_FAILED:detail_rolling"])
        self.assertEqual(state["started_at"], BASE["started_at"])

    def test_token_rejected_is_alerted_immediately(self):
        lines, _ = sa.evaluate(None, "TOKEN_REJECTED", 40, BASE)
        self.assertEqual(lines, ["[경고] 상태 API 가 토큰을 거부함 (APP_METRICS_TOKEN 확인)"])

    def test_deploy_and_restart_are_told_apart(self):
        deploy, _ = sa.evaluate(status(rev="bbbbbbb2", started="2026-11-28T01:00:00Z"), None, 40, BASE)
        self.assertEqual(len(deploy), 1)
        self.assertTrue(deploy[0].startswith("[알림] 배포됨 `bbbbbbb`"))
        restart, _ = sa.evaluate(status(started="2026-11-28T01:00:00Z"), None, 40, BASE)
        self.assertIn("다시 시작됨", restart[0])

    def test_five_xx_increase(self):
        lines, state = sa.evaluate(status(five_xx=3, recent=[{"status": 500, "route": "/api/match"}]), None, 40, BASE)
        self.assertEqual(lines, ["[알림] 5xx 3건 늘어남 (최근: 500 /api/match)"])
        again, _ = sa.evaluate(status(five_xx=3), None, 40, state)
        self.assertEqual(again, [])

    def test_five_xx_counter_reset_by_restart_is_not_increase(self):
        prev = dict(BASE, five_xx=10)
        lines, _ = sa.evaluate(status(rev="bbbbbbb2", started="2026-11-28T01:00:00Z", five_xx=0), None, 40, prev)
        self.assertEqual(len(lines), 1)
        self.assertIn("배포됨", lines[0])

    def test_disk_threshold(self):
        self.assertEqual(sa.evaluate(status(), None, 84, BASE)[0], [])
        lines, _ = sa.evaluate(status(), None, 85, BASE)
        self.assertEqual(lines, ["[경고] 디스크 사용량 85% 초과"])

    def test_first_run_has_no_events(self):
        lines, state = sa.evaluate(status(), None, 40, {})
        self.assertEqual(lines, [])
        self.assertEqual(state["revision"], "aaaaaaa1")


class SummaryTest(unittest.TestCase):

    def test_summary_lists_jobs_and_data(self):
        s = status()
        s["collection"]["jobs"] = [{"batchType": "detail_rolling", "lastSuccessAt": "2026-11-27T12:30:00Z",
                                    "lastNote": "withText=992 noText=8 malformed=0 failed=0",
                                    "runs7d": 28, "failedRuns7d": 0}]
        s["collection"]["data"] = {"games": 40122, "reviewTextWrites24h": 3982, "textVectorMissing": 42}
        text = sa.summary_text(s, None, 41, now=datetime(2026, 11, 28, 0, 0, tzinfo=timezone.utc))
        self.assertIn("2026-11-28 09:00 KST", text)
        self.assertIn("[정상] 경고 없음", text)
        self.assertIn("ok 상세 수집", text)
        self.assertIn("11-27 21:30", text)
        self.assertIn("게임 40,122, 24시간 리뷰 저장 3,982", text)
        self.assertIn("설명문 벡터 없음 42", text)
        self.assertIn("(4일째)", text)

    def test_summary_defaults_missing_text_vector_count_to_zero(self):
        s = status()
        s["collection"]["data"] = {"games": 40122}
        text = sa.summary_text(s, None, 41, now=datetime(2026, 11, 28, 0, 0, tzinfo=timezone.utc))
        self.assertIn("설명문 벡터 없음 0", text)

    def test_summary_when_unreachable(self):
        text = sa.summary_text(None, "UNREACHABLE", 41)
        self.assertIn("[경고] 상태 API 를 부르지 못함", text)

    def test_summary_adds_ops_lines_when_present(self):
        s = status()
        s["ops"] = {
            "overview": {"aiCallsYesterday": 120, "blockedYesterday": 3, "clientErrorsYesterday": 1,
                         "inflowYesterday": [{"source": "reddit", "visitors": 12}, {"source": "direct", "visitors": 4}]},
            "ai": {"providers": [{"provider": "groq", "callsToday": 40, "usedPercent": 4},
                                 {"provider": "gemini", "callsToday": 2, "usedPercent": None}]},
        }
        text = sa.summary_text(s, None, 41, now=datetime(2026, 12, 3, 0, 0, tzinfo=timezone.utc))
        self.assertIn("어제 유입 reddit 12, direct 4", text)
        self.assertIn("groq 40(4%)", text)
        self.assertIn("gemini 2 /", text)
        self.assertIn("차단 요청 어제 3", text)

    # ops 가 없는 예전 백엔드 응답이면 운영 줄을 붙이지 않는다
    def test_summary_without_ops_has_no_ops_lines(self):
        text = sa.summary_text(status(), None, 41, now=datetime(2026, 12, 3, 0, 0, tzinfo=timezone.utc))
        self.assertNotIn("AI 어제", text)

    def test_ops_warning_labels(self):
        self.assertIn("gemini-embed", sa.issue_text("AI_QUOTA_NEAR:gemini-embed"))
        self.assertIn("5배", sa.issue_text("ABUSE_SPIKE:requests"))


NOW = datetime(2026, 12, 10, 0, 0, tzinfo=timezone.utc)
MB = 1024 * 1024


class BackupIssueTest(unittest.TestCase):

    def test_fresh_and_large_dump_is_fine(self):
        self.assertIsNone(sa.backup_issue((NOW - timedelta(hours=20), 251 * MB), NOW))

    def test_dump_older_than_26_hours_is_stale(self):
        self.assertIsNone(sa.backup_issue((NOW - timedelta(hours=25, minutes=59), 251 * MB), NOW))
        self.assertEqual(sa.backup_issue((NOW - timedelta(hours=26, minutes=1), 251 * MB), NOW), "BACKUP_STALE")

    def test_no_dump_is_stale(self):
        self.assertEqual(sa.backup_issue(None, NOW), "BACKUP_STALE")

    def test_dump_under_1mb_is_small(self):
        self.assertEqual(sa.backup_issue((NOW - timedelta(hours=1), MB - 1), NOW), "BACKUP_SMALL")


class LatestBackupTest(unittest.TestCase):

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.dir = self.tmp.name

    def tearDown(self):
        self.tmp.cleanup()

    def put(self, name, size, when):
        path = os.path.join(self.dir, name)
        with open(path, "wb") as f:
            f.write(b"x" * size)
        os.utime(path, (when.timestamp(), when.timestamp()))

    def test_picks_newest_dump_by_mtime(self):
        self.put("steamgames-20261208.sql.gz", 30, NOW - timedelta(days=2))
        self.put("steamgames-20261209.sql.gz", 20, NOW - timedelta(hours=20))
        when, size = sa.latest_backup(self.dir)
        self.assertEqual(size, 20)
        self.assertEqual(when, NOW - timedelta(hours=20))

    # 쓰는 중인 임시 파일이나 다른 파일은 백업으로 치지 않는다
    def test_ignores_files_that_are_not_dumps(self):
        self.put("steamgames-20261208.sql.gz", 30, NOW - timedelta(days=2))
        self.put("steamgames-20261209.sql.gz.tmp", 5, NOW - timedelta(minutes=1))
        self.put("notes.txt", 5, NOW)
        self.assertEqual(sa.latest_backup(self.dir)[1], 30)

    def test_empty_or_missing_dir_is_none(self):
        self.assertIsNone(sa.latest_backup(self.dir))
        self.assertIsNone(sa.latest_backup(os.path.join(self.dir, "nope")))


class BackupAlertTest(unittest.TestCase):

    def test_backup_issue_is_alerted_and_resolved(self):
        lines, state = sa.evaluate(status(), None, 40, BASE, backup="BACKUP_STALE")
        self.assertEqual(lines, ["[경고] DB 백업이 26시간 넘게 새로 생기지 않음 (backup.sh, cron-backup.log 확인)"])
        lines, _ = sa.evaluate(status(), None, 40, state, backup=None)
        self.assertEqual(lines, ["[해결] DB 백업이 26시간 넘게 새로 생기지 않음 (backup.sh, cron-backup.log 확인)"])

    def test_small_backup_text(self):
        self.assertEqual(sa.issue_text("BACKUP_SMALL"), "가장 최근 DB 백업이 1MB 미만 (덤프 실패 의심)")

    # 상태 API 를 못 불러도 백업은 서버 파일만 보므로 따로 알린다
    def test_backup_issue_is_alerted_even_when_api_is_unreachable(self):
        lines, _ = sa.evaluate(None, "UNREACHABLE", 40, BASE, backup="BACKUP_STALE")
        self.assertEqual(lines, ["[경고] DB 백업이 26시간 넘게 새로 생기지 않음 (backup.sh, cron-backup.log 확인)"])

    # 서버에서 직접 보는 백업과 디스크는 API 를 못 불러도 지금 값으로 판정한다
    def test_local_checks_resolve_even_when_api_is_unreachable(self):
        prev = dict(BASE, issues=["BACKUP_STALE", "DISK_HIGH", "JOB_FAILED:detail_rolling"])
        lines, state = sa.evaluate(None, "UNREACHABLE", 40, prev, backup=None)
        self.assertEqual(sorted(lines), sorted([
            "[해결] DB 백업이 26시간 넘게 새로 생기지 않음 (backup.sh, cron-backup.log 확인)",
            "[해결] 디스크 사용량 85% 초과",
        ]))
        self.assertEqual(state["issues"], ["JOB_FAILED:detail_rolling"])

    def test_summary_shows_latest_backup(self):
        latest = (datetime(2026, 12, 9, 3, 31, tzinfo=timezone.utc), 251 * MB)
        text = sa.summary_text(status(), None, 41, now=NOW, backup=latest)
        self.assertIn("백업 12-09 12:31 251MB", text)

    def test_summary_flags_missing_backup(self):
        text = sa.summary_text(status(), None, 41, now=NOW, backup=None)
        self.assertIn("백업 없음", text)

    def test_summary_shows_backup_when_api_is_unreachable(self):
        latest = (datetime(2026, 12, 9, 3, 31, tzinfo=timezone.utc), 251 * MB)
        text = sa.summary_text(None, "UNREACHABLE", 41, now=NOW, backup=latest)
        self.assertIn("백업 12-09 12:31 251MB", text)


class ReadEnvTest(unittest.TestCase):

    def test_missing_file_is_empty(self):
        self.assertEqual(sa.read_env("/nonexistent/.env"), {})


if __name__ == "__main__":
    unittest.main()
