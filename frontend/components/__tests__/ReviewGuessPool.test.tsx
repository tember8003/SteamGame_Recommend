import '@testing-library/jest-dom/vitest';
import { afterEach, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import ReviewGuessPage from '@/app/[locale]/steam/review-guess/page';
import { reviewGuessAnswer, reviewGuessStart } from '@/lib/api';
import { LocaleProvider, type Locale } from '@/lib/i18n/LocaleProvider';

vi.mock('@/lib/api', () => ({
  reviewGuessStart: vi.fn(), reviewGuessAnswer: vi.fn(), reviewGuessResult: vi.fn(),
}));

afterEach(() => { cleanup(); vi.resetAllMocks(); });

const round = {
  roundIndex: 0,
  positiveReview: '[b]멋진 게임이에요[/b]', negativeReview: '[i]아쉬운 게임이에요[/i]',
  machineTranslated: true,
  positiveReviewOriginal: '[b]A wonderful game[/b]', negativeReviewOriginal: '[i]A disappointing game[/i]',
  gameOptions: [1, 2, 3].map((appid) => ({ appid, name: `Game ${appid}`, imageUrl: '' })),
};

function renderQuiz(locale: Locale = 'ko') {
  return render(<LocaleProvider locale={locale}><ReviewGuessPage /></LocaleProvider>);
}

it('한국어 번역 리뷰는 카드별로 원문을 전환하고 다음 라운드에서 번역으로 돌아온다', async () => {
  vi.mocked(reviewGuessStart).mockResolvedValue({ sessionId: 'pool-test', rounds: [round, { ...round, roundIndex: 1 }] });
  vi.mocked(reviewGuessAnswer).mockResolvedValue({ correct: true, gameCompleted: false, nextRoundIndex: 1, correctGameName: 'Game 1', currentScore: 1 });
  renderQuiz();
  fireEvent.click(screen.getByRole('button', { name: '게임 시작' }));
  expect(await screen.findAllByText('기계 번역')).toHaveLength(2);
  expect(reviewGuessStart).toHaveBeenCalledWith('ko');
  const [positive, negative] = screen.getAllByRole('article');
  expect(within(positive).getByText('멋진 게임이에요')).toBeInTheDocument();
  fireEvent.click(within(positive).getByRole('button', { name: '원문 보기' }));
  expect(within(positive).getByText('A wonderful game')).toBeInTheDocument();
  expect(within(positive).queryByText('멋진 게임이에요')).not.toBeInTheDocument();
  expect(within(negative).getByText('아쉬운 게임이에요')).toBeInTheDocument();
  fireEvent.click(within(positive).getByRole('button', { name: '번역 보기' }));
  expect(within(positive).getByText('멋진 게임이에요')).toBeInTheDocument();
  fireEvent.click(within(positive).getByRole('button', { name: '원문 보기' }));
  fireEvent.click(within(negative).getByRole('button', { name: '원문 보기' }));
  expect(within(negative).getByText('A disappointing game')).toBeInTheDocument();
  fireEvent.click(screen.getByRole('button', { name: /Game 1/ }));
  fireEvent.click(await screen.findByRole('button', { name: '다음 라운드' }));
  expect(screen.getByText('멋진 게임이에요')).toBeInTheDocument();
  expect(screen.getByText('아쉬운 게임이에요')).toBeInTheDocument();
  expect(screen.getAllByRole('button', { name: '원문 보기' })).toHaveLength(2);
  expect(screen.queryByText('A wonderful game')).not.toBeInTheDocument();
});

it('영어 화면은 번역 표시와 토글을 보여 주지 않는다', async () => {
  vi.mocked(reviewGuessStart).mockResolvedValue({ sessionId: 'pool-test', rounds: [round] });
  renderQuiz('en');
  fireEvent.click(screen.getByRole('button', { name: 'Start Game' }));
  expect(await screen.findByText('멋진 게임이에요')).toBeInTheDocument();
  expect(reviewGuessStart).toHaveBeenCalledWith('en');
  expect(screen.queryByText('Machine translated')).not.toBeInTheDocument();
  expect(screen.queryByRole('button', { name: 'Show original' })).not.toBeInTheDocument();
});

it.each([
  { locale: 'ko' as const, start: '게임 시작', notice: '리뷰 문제를 준비하고 있어요. 잠시 후 다시 찾아와 주세요.' },
  { locale: 'en' as const, start: 'Start Game', notice: 'Review questions are being prepared. Please come back later.' },
])('$locale 시작 요청의 503은 준비 안내를 보여 주고 다시 시작할 수 있다', async ({ locale, start, notice }) => {
  vi.mocked(reviewGuessStart).mockRejectedValueOnce(new Error('POST /api/review-guess/start failed: 503'))
    .mockResolvedValueOnce({ sessionId: 'pool-test', rounds: [round] });
  renderQuiz(locale);
  fireEvent.click(screen.getByRole('button', { name: start }));
  expect(await screen.findByText(notice)).toBeInTheDocument();
  fireEvent.click(screen.getByRole('button', { name: start }));
  expect(await screen.findByText('멋진 게임이에요')).toBeInTheDocument();
  expect(screen.queryByText(notice)).not.toBeInTheDocument();
});

it('원문이 없는 번역 리뷰는 빈 원문으로 전환하지 않는다', async () => {
  vi.mocked(reviewGuessStart).mockResolvedValue({ sessionId: 'pool-test', rounds: [{ ...round, positiveReviewOriginal: null, negativeReviewOriginal: null }] });
  renderQuiz();
  fireEvent.click(screen.getByRole('button', { name: '게임 시작' }));
  expect(await screen.findAllByText('기계 번역')).toHaveLength(2);
  expect(screen.getByText('멋진 게임이에요')).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: '원문 보기' })).not.toBeInTheDocument();
});
