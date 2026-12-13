import { StrictMode } from 'react';
import '@testing-library/jest-dom/vitest';
import { afterEach, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import ChoicePage from '@/app/[locale]/steam/choice/page';
import ReviewGuessPage from '@/app/[locale]/steam/review-guess/page';
import { choiceStart, reviewGuessAnswer, reviewGuessStart } from '@/lib/api';

vi.mock('@/lib/i18n/useT', () => ({ useT: () => (key: string) => key }));
vi.mock('@/lib/api', () => ({
  choiceStart: vi.fn(), choiceSelect: vi.fn(), choiceResult: vi.fn(),
  reviewGuessStart: vi.fn(), reviewGuessAnswer: vi.fn(), reviewGuessResult: vi.fn(),
}));
vi.mock('@/components/GameCard', () => ({ default: () => null }));

afterEach(() => { cleanup(); vi.resetAllMocks(); });

it('개발 모드의 효과 재실행 뒤에도 월드컵 첫 라운드를 표시한다', async () => {
  const option = { usedTags: [], recommendedGame: [{ appid: 1, name: 'Test Game', headerImage: '' }], review: [] };
  vi.mocked(choiceStart).mockResolvedValue({ sessionId: 'local-test', rounds: [{ roundIndex: 0, game1: option, game2: option }] });
  render(<StrictMode><ChoicePage /></StrictMode>);
  fireEvent.click(screen.getByRole('button', { name: 'choice.start' }));
  expect((await screen.findAllByRole('button', { name: /Test Game/ })).length).toBe(2);
});

it('개발 모드의 효과 재실행 뒤에도 리뷰 맞히기 첫 라운드를 표시한다', async () => {
  vi.mocked(reviewGuessStart).mockResolvedValue({ sessionId: 'local-test', rounds: [{
    roundIndex: 0, positiveReview: 'Positive review fixture', negativeReview: 'Negative review fixture',
    gameOptions: [{ appid: 1, name: 'Test Game', imageUrl: '' }],
  }] });
  render(<StrictMode><ReviewGuessPage /></StrictMode>);
  fireEvent.click(screen.getByRole('button', { name: 'reviewGuess.start' }));
  expect(await screen.findByText('Positive review fixture')).toBeTruthy();
});

it.each([
  { label: '문자가 많은 리뷰', text: 'Long review '.repeat(70) },
  { label: '줄바꿈이 많은 짧은 리뷰', text: '짧은 줄\n'.repeat(50) },
])('$label를 펼쳐 읽고 다음 문제에서는 접힌 상태로 시작한다', async ({ text }) => {
  const round = { roundIndex: 0, positiveReview: text, negativeReview: 'Short review',
    gameOptions: [{ appid: 1, name: 'Test Game', imageUrl: '', description: 'Choice spoiler description' }] };
  vi.mocked(reviewGuessStart).mockResolvedValue({ sessionId: 'local-test', rounds: [round, { ...round, roundIndex: 1 }] });
  vi.mocked(reviewGuessAnswer).mockResolvedValue({ correct: true, gameCompleted: false, nextRoundIndex: 1, correctGameName: 'Test Game', currentScore: 1 });
  const { container } = render(<ReviewGuessPage />);
  fireEvent.click(screen.getByRole('button', { name: 'reviewGuess.start' }));
  const expand = await screen.findByText(/reviewGuess.readFullReview/);
  expect(container.querySelector('details')?.open).toBe(false);
  fireEvent.click(expand);
  expect(container.querySelector('details')?.open).toBe(true);
  expect(screen.queryByText('Choice spoiler description')).toBeNull();
  fireEvent.click(screen.getByRole('button', { name: /Test Game/ }));
  fireEvent.click(await screen.findByRole('button', { name: 'reviewGuess.nextRound' }));
  expect(container.querySelector('details')?.open).toBe(false);
  expect(screen.getByRole('heading', { name: 'game.round' })).toHaveFocus();
});
