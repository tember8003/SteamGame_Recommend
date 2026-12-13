import argparse
import json
import math
from pathlib import Path
import subprocess
import sys

from .clients import Cache, Ollama, Steam
from .pipeline import Pipeline, fingerprint


DEFAULT_DATA = Path(__file__).resolve().parent.parent / 'data'


def positive_int(text):
    value = int(text)
    if value < 1:
        raise argparse.ArgumentTypeError('양의 정수가 필요하다')
    return value


def nonnegative(text):
    value = float(text)
    if value < 0 or not math.isfinite(value):
        raise argparse.ArgumentTypeError('0 이상의 유한한 수가 필요하다')
    return value


def parser():
    p = argparse.ArgumentParser(description='로컬 리뷰 퀴즈 검수 도구')
    commands = p.add_subparsers(dest='command', required=True)
    for name in ['candidates', 'fetch', 'aliases', 'screen', 'judge', 'translate', 'review', 'render', 'export', 'eval']:
        c = commands.add_parser(name)
        c.add_argument('--batch', required=True)
        c.add_argument('--data-dir', type=Path, default=DEFAULT_DATA)
        if name == 'candidates':
            c.add_argument('--limit', type=positive_int, default=100)
            c.add_argument('--min-reviews', type=int, default=3500)
            c.add_argument('--psql-cmd', default='docker exec -i steamgames-postgres psql -U steam -d steamgames')
        if name == 'fetch':
            c.add_argument('--per-side', type=positive_int, default=40)
            c.add_argument('--delay', type=nonnegative, default=1.5)
            c.add_argument('--max-games', type=positive_int)
            c.add_argument('--retry-waits', type=nonnegative, nargs=3, default=[30, 60, 120])
            c.add_argument('--timeout', type=positive_int, default=60)
        if name == 'aliases':
            c.add_argument('--appid', type=positive_int)
            c.add_argument('--add')
            c.add_argument('--source', default='manual')
        if name in ['judge', 'translate', 'eval']:
            c.add_argument('--model', default='qwen3:4b')
            c.add_argument('--ollama', default='http://localhost:11434')
            c.add_argument('--model-attempts', type=positive_int, default=2)
            c.add_argument('--timeout', type=positive_int, default=120)
            if name != 'eval':
                c.add_argument('--max-tries-per-side', type=positive_int, default=6)
            else:
                c.add_argument('--sample', type=positive_int, default=40)
        if name == 'export':
            c.add_argument('--out', required=True, type=Path)
        if name == 'review':
            actions = c.add_subparsers(dest='action', required=True)
            listing = actions.add_parser('list')
            listing.add_argument('--status', default='pending')
            for action in ['show', 'approve', 'reject']:
                a = actions.add_parser(action)
                a.add_argument('--appid', required=True, type=positive_int)
                if action == 'approve':
                    a.add_argument('--note', default='')
                if action == 'reject':
                    a.add_argument('--reason', required=True)
            actions.add_parser('approve-all-ready').add_argument('--confirm', action='store_true')
    return p


def emit(value):
    print(json.dumps(value, ensure_ascii=False, indent=2))


def main(argv=None):
    args = parser().parse_args(argv)
    try:
        p = Pipeline(args.data_dir, args.batch)
        command = args.command
        if command == 'candidates':
            emit({'candidates': p.candidates(args.limit, args.min_reviews, args.psql_cmd)})
        elif command == 'fetch':
            p.fetch(Steam(delay=args.delay, retries=args.retry_waits, timeout=args.timeout), args.per_side, args.max_games)
            emit({'fetched': sum(p.raw(g['appid']).get('status') == 'FETCHED' for g in p.games())})
        elif command == 'aliases':
            emit(p.aliases(args.appid, args.add, args.source))
        elif command == 'screen':
            emit(p.screened())
        elif command in ['judge', 'translate', 'eval']:
            model = Ollama(Cache(args.data_dir / 'cache.jsonl'), model=args.model, url=args.ollama,
                           retries=args.model_attempts, timeout=args.timeout)
            if command == 'eval':
                emit(p.evaluate(model, args.sample))
            else:
                getattr(p, command)(model, args.max_tries_per_side)
                emit(p.report_counts())
        elif command == 'render':
            p.render()
            print(p.directory / 'review.md')
        elif command == 'export':
            emit({'exported': p.export(args.out)})
        elif args.action == 'list':
            decisions = p.decisions()
            for gid, state in p.states().items():
                decision = decisions.get(gid)
                pending = decision is None or decision.get('snapshot') != fingerprint(p.state(gid)) or state['status'] != p.state(gid)['status']
                if args.status == 'all' or (args.status == 'pending' and pending) or state['status'] == args.status.upper():
                    emit({'appid': int(gid), 'status': state['status'], 'reason': state.get('reason'), 'decision': decision})
        elif args.action == 'show':
            emit(p.display(args.appid))
        elif args.action in ['approve', 'reject']:
            p.decide(args.appid, 'APPROVED' if args.action == 'approve' else 'REJECTED',
                     args.note if args.action == 'approve' else args.reason)
        elif args.action == 'approve-all-ready':
            if not args.confirm:
                raise ValueError('approve-all-ready requires --confirm')
            for gid, state in p.states().items():
                if state['status'] == 'READY':
                    p.decide(gid, 'APPROVED', 'approve-all-ready --confirm')
        return 0
    except (ValueError, OSError, KeyError, TypeError, subprocess.SubprocessError) as error:
        print(f'오류: {error}', file=sys.stderr)
        return 1


if __name__ == '__main__':
    sys.exit(main())
