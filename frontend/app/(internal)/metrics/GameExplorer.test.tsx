import '@testing-library/jest-dom/vitest';
import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import GameExplorer from './GameExplorer';

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

it('어드민 API만 사용해 검색하고 엔진 순위와 공통 태그를 비교한다', async () => {
  const seed = { appid: 1, name: 'Portal', image: null };
  const game = { appid: 2, name: 'Portal 2', image: null, similarity: 0.92, commonTags: ['Puzzle'] };
  const fetcher = vi.fn()
    .mockResolvedValueOnce(Response.json([seed]))
    .mockResolvedValueOnce(Response.json({ seed: { ...seed, reviews: 50, tags: ['Puzzle'], genres: null, available: ['GEMINI', 'GNN'] }, engines: [
      { engine: 'GEMINI', available: true, games: [game], elapsedMs: 2 },
      { engine: 'GNN', available: true, games: [game], elapsedMs: 3 },
      { engine: 'BGE_M3', available: false, games: [], elapsedMs: 0 },
    ] }));
  vi.stubGlobal('fetch', fetcher);
  render(<GameExplorer token="test" onUnauthorized={vi.fn()} />);
  fireEvent.change(screen.getByLabelText('게임 이름 또는 AppID'), { target: { value: 'Portal' } });
  fireEvent.click(screen.getByRole('button', { name: '검색' }));
  fireEvent.click(await screen.findByRole('button', { name: /Portal/ }));
  const table = await screen.findByLabelText('엔진별 추천 순위');
  expect(within(table).getAllByText('1위')).toHaveLength(2);
  expect(screen.getByText('Puzzle')).toBeInTheDocument();
  expect(screen.getByText(/벡터 없음/)).toBeInTheDocument();
  expect(fetcher.mock.calls.map(args => args[0].split('/api/')[1])).toEqual([
    'metrics/games/search?q=Portal', 'metrics/games/1/compare',
  ]);
  for (const [, options] of fetcher.mock.calls) {
    expect(options.headers['X-Metrics-Token']).toBe('test');
    expect(options.cache).toBe('no-store');
  }
});

it('인증이 만료되면 공통 토큰 화면으로 돌아간다', async () => {
  const expired = vi.fn();
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(null, { status: 401 })));
  render(<GameExplorer token="test" onUnauthorized={expired} />);
  fireEvent.change(screen.getByLabelText('게임 이름 또는 AppID'), { target: { value: '730' } });
  fireEvent.click(screen.getByRole('button', { name: '검색' }));
  await vi.waitFor(() => expect(expired).toHaveBeenCalled());
});
