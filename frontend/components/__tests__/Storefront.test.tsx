import { afterEach, describe, expect, it, vi } from 'vitest';
import '@testing-library/jest-dom/vitest';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { renderToString } from 'react-dom/server';
import { LocaleProvider } from '@/lib/i18n/LocaleProvider';
import Home from '../../app/[locale]/page';
import { recommendMatch, recommendRandom } from '@/lib/api';
vi.mock('@/lib/api', () => ({ recommendMatch: vi.fn(), recommendRandom: vi.fn(), recommendSimilar: vi.fn() }));
vi.mock('@/lib/taste/api', () => ({ recordTasteEvent: vi.fn() }));
afterEach(() => { cleanup(); vi.resetAllMocks(); });
const result = { games: [{ appid: 400, name: 'Portal', headerImage: '/portal.jpg', krw: { finalCents: 1100000 } }], reviews: [], explanations: [], shortfall: false, criteria: { nlParseFailed: false } };

describe('홈 게임 진열', () => {
  it('필터 변경이 실패하면 이전 게임을 새 조건의 결과처럼 표시하지 않는다', async () => {
    vi.mocked(recommendMatch).mockResolvedValueOnce(result).mockRejectedValueOnce(new Error('network'));
    render(<LocaleProvider locale="ko"><Home /></LocaleProvider>);
    fireEvent.click(screen.getByRole('button', { name: '세일 중' }));
    expect(await screen.findByRole('heading', { name: 'Portal' })).toBeVisible();
    fireEvent.click(screen.getByRole('button', { name: 'Steam Deck 호환' }));
    await screen.findByRole('alert');
    expect(screen.queryByRole('heading', { name: 'Portal' })).not.toBeInTheDocument();
    expect(screen.queryByText('선택한 조건으로 찾은 게임이에요')).not.toBeInTheDocument();
  });
  it('다른 게임 보기 요청을 재시도할 때 기존 게임 제외 조건을 유지한다', async () => {
    vi.mocked(recommendRandom).mockRejectedValueOnce(new Error('network')).mockResolvedValueOnce({ recommendedGame: [], review: [], usedTags: [] });
    render(<LocaleProvider locale="ko"><Home /></LocaleProvider>);
    fireEvent.click(screen.getByRole('button', { name: /다른 게임 보기/ }));
    const retry = await screen.findByRole('button', { name: '다시 시도' });
    fireEvent.click(retry);
    await waitFor(() => expect(recommendRandom).toHaveBeenCalledTimes(2));
    expect(vi.mocked(recommendRandom).mock.calls[1][1].excludeAppids).toEqual(vi.mocked(recommendRandom).mock.calls[0][1].excludeAppids);
  });
  it.each(['ko', 'en'] as const)('%s 초기 HTML에 실제 게임과 취향 기능이 있고 가짜 가격은 없다', locale => {
    const html = renderToString(<LocaleProvider locale={locale}><Home /></LocaleProvider>);
    expect(html).toContain('Hades');
    expect(html).toContain('Hollow Knight');
    expect(html).toContain(`/${locale}/taste/test`);
    expect(html).toContain(`/${locale}/library`);
    expect(html).not.toContain('₩13,500');
    expect(html).not.toContain('98%');
  });
  it('세일 필터는 기존 match API를 호출하고 실제 응답으로 진열한다', async () => {
    vi.mocked(recommendMatch).mockResolvedValue(result);
    render(<LocaleProvider locale="ko"><Home /></LocaleProvider>);
    fireEvent.click(screen.getByRole('button', { name: '세일 중' }));
    await waitFor(() => expect(recommendMatch).toHaveBeenCalledWith(expect.objectContaining({ onSale: true, currency: 'KRW' })));
    expect(await screen.findByRole('heading', { name: 'Portal' })).toBeVisible();
    expect(screen.getByText('₩11,000')).toBeVisible();
  });
  it('요청 실패를 알리고 재시도할 수 있다', async () => {
    vi.mocked(recommendRandom).mockRejectedValue(new Error('network'));
    render(<LocaleProvider locale="ko"><Home /></LocaleProvider>);
    fireEvent.click(screen.getByRole('button', { name: /다른 게임 보기/ }));
    expect(await screen.findByRole('alert')).toHaveTextContent('불러오지 못했어요');
    expect(screen.getByRole('button', { name: '다시 시도' })).toBeEnabled();
  });
  it('API가 빈 목록을 주면 안내를 표시한다', async () => {
    vi.mocked(recommendRandom).mockResolvedValue({ recommendedGame: [], review: [], usedTags: [] });
    render(<LocaleProvider locale="ko"><Home /></LocaleProvider>);
    fireEvent.click(screen.getByRole('button', { name: /다른 게임 보기/ }));
    expect(await screen.findByText('조건에 맞는 게임이 없어요')).toBeVisible();
  });

  it('다른 게임 보기를 여러 번 누르면 직전 6개만이 아니라 지금까지 본 게임을 누적해 제외한다', async () => {
    vi.mocked(recommendRandom)
      .mockResolvedValueOnce({
        recommendedGame: [
          { appid: 9001, name: 'Batch 1 A', headerImage: '/a.jpg' },
          { appid: 9002, name: 'Batch 1 B', headerImage: '/b.jpg' },
        ],
        review: [],
        usedTags: [],
      })
      .mockResolvedValueOnce({
        recommendedGame: [{ appid: 9003, name: 'Batch 2 A', headerImage: '/c.jpg' }],
        review: [],
        usedTags: [],
      });

    render(<LocaleProvider locale="ko"><Home /></LocaleProvider>);
    fireEvent.click(screen.getByRole('button', { name: /다른 게임 보기/ }));
    expect(await screen.findByRole('heading', { name: 'Batch 1 A' })).toBeVisible();

    const firstExcluded = vi.mocked(recommendRandom).mock.calls[0][1].excludeAppids ?? [];
    expect(firstExcluded.length).toBeGreaterThan(0);

    fireEvent.click(screen.getByRole('button', { name: /다른 게임 보기/ }));
    expect(await screen.findByRole('heading', { name: 'Batch 2 A' })).toBeVisible();

    const secondExcluded = vi.mocked(recommendRandom).mock.calls[1][1].excludeAppids ?? [];
    // 첫 진열 게임과 첫 번째 다른 게임 보기 결과(9001, 9002)가 모두 누적 제외되어야 한다
    expect(secondExcluded).toEqual(expect.arrayContaining([...firstExcluded, 9001, 9002]));
  });
});
