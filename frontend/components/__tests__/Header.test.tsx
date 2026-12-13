import { afterEach, describe, expect, it, vi } from 'vitest';
import { usePathname, useRouter } from 'next/navigation';
import '@testing-library/jest-dom/vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { LocaleProvider } from '@/lib/i18n/LocaleProvider';
import Header from '../Header';
import Sidebar from '../Sidebar';
afterEach(() => { cleanup(); vi.mocked(usePathname).mockReturnValue('/en'); vi.clearAllMocks(); });
describe('공통 탐색', () => {
  it('현재 기능을 사이드바에서 표시한다', () => {
    vi.mocked(usePathname).mockReturnValue('/ko/steam/input');
    render(<LocaleProvider locale="ko"><Sidebar /></LocaleProvider>);
    expect(screen.getByRole('link', { name: /AI 문장 추천/ })).toHaveAttribute('aria-current', 'page');
  });
  it('검색은 현재 언어의 기존 조건 맞춤 화면으로 전달한다', () => {
    render(<LocaleProvider locale="ko"><Header /></LocaleProvider>);
    fireEvent.change(screen.getByRole('textbox'), { target: { value: '조용한 농장 게임' } });
    fireEvent.submit(screen.getByRole('textbox').closest('form')!);
    expect(useRouter().push).toHaveBeenCalledWith('/ko/steam/match?q=' + encodeURIComponent('조용한 농장 게임'));
  });
  it('로고 링크는 현재 언어의 홈으로 이동한다', () => {
    render(<LocaleProvider locale="ko"><Header /></LocaleProvider>);
    expect(screen.getByRole('link', { name: 'Playalike home' })).toHaveAttribute('href', '/ko');
  });
  it('메뉴를 열고 기능을 고르면 서랍을 닫는다', () => {
    render(<LocaleProvider locale="ko"><Header /></LocaleProvider>);
    fireEvent.click(screen.getByRole('button', { name: '메뉴 열기' }));
    expect(screen.getByRole('dialog')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('link', { name: /AI 문장 추천/ }));
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  });
});
