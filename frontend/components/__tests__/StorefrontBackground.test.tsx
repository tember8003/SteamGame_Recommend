import { afterEach, expect, it, vi } from 'vitest';
import '@testing-library/jest-dom/vitest';
import { cleanup, render, screen, fireEvent } from '@testing-library/react';
import StorefrontBackground from '../StorefrontBackground';
afterEach(() => { cleanup(); vi.unstubAllGlobals(); vi.restoreAllMocks(); });
it('가로 보기 터치 기기에서도 영상을 불러오지 않는다', () => {
  vi.spyOn(HTMLMediaElement.prototype, 'play').mockResolvedValue();
  vi.stubGlobal('matchMedia', vi.fn(query => ({ matches: query.includes('pointer: coarse'), addEventListener: vi.fn(), removeEventListener: vi.fn() })));
  const { container } = render(<StorefrontBackground />);
  expect(container.querySelector('video')).toBeNull();
});
it('움직임 줄이기 설정에서는 영상 소스와 재생 버튼을 만들지 않는다', () => {
  vi.stubGlobal('matchMedia', vi.fn(() => ({ matches: true, addEventListener: vi.fn(), removeEventListener: vi.fn() })));
  const { container } = render(<StorefrontBackground />);
  expect(container.querySelector('video')).toBeNull();
  expect(screen.queryByRole('button')).toBeNull();
});
it('재생 버튼 없이 영상을 표시하고 숨겨진 탭에서는 자동으로 멈춘다', () => {
  vi.stubGlobal('matchMedia', vi.fn(() => ({ matches: false, addEventListener: vi.fn(), removeEventListener: vi.fn() })));
  const play = vi.spyOn(HTMLMediaElement.prototype, 'play').mockResolvedValue();
  const pause = vi.spyOn(HTMLMediaElement.prototype, 'pause').mockImplementation(() => {});
  const hidden = vi.spyOn(document, 'hidden', 'get').mockReturnValue(false);
  const { container } = render(<StorefrontBackground />);
  expect(container.querySelector('video')).not.toBeNull();
  expect(screen.queryByRole('button')).toBeNull();
  hidden.mockReturnValue(true);
  fireEvent(document, new Event('visibilitychange'));
  expect(pause).toHaveBeenCalled();
  play.mockClear();
  hidden.mockReturnValue(false);
  fireEvent(document, new Event('visibilitychange'));
  expect(play).toHaveBeenCalled();
});
it('데이터 절약 설정에서는 데스크톱에서도 영상을 불러오지 않는다', () => {
  vi.stubGlobal('matchMedia', vi.fn(() => ({ matches: false, addEventListener: vi.fn(), removeEventListener: vi.fn() })));
  vi.stubGlobal('navigator', Object.assign(Object.create(navigator), { connection: { saveData: true } }));
  const { container } = render(<StorefrontBackground />);
  expect(container.querySelector('video')).toBeNull();
});
