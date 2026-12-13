import { afterEach, describe, expect, it, vi } from 'vitest';
import '@testing-library/jest-dom/vitest';
import { cleanup, render, screen } from '@testing-library/react';
import { renderToString } from 'react-dom/server';
import { LocaleProvider } from '@/lib/i18n/LocaleProvider';
import SiteShell from '@/components/SiteShell';
import Home from '../page';
vi.mock('@/lib/taste/api', () => ({ recordTasteEvent: vi.fn() }));
afterEach(cleanup);
describe('홈과 공통 탐색', () => {
  it.each(['ko', 'en'] as const)('%s 화면에 주요 기능 링크와 하나의 제목을 제공한다', locale => {
    const { container } = render(<LocaleProvider locale={locale}><SiteShell><Home /></SiteShell></LocaleProvider>);
    expect(screen.getAllByRole('heading', { level: 1 })).toHaveLength(1);
    expect(screen.getAllByRole('banner')).toHaveLength(1);
    for (const path of ['/taste/test', '/steam/choice', '/library', '/steam', '/steam/random', '/steam/input', '/steam/similar']) {
      expect(container.querySelector(`a[href="/${locale}${path}"]`)).toBeInTheDocument();
    }
    expect(container.querySelector(`a[href="/${locale}/steam/review-guess"]`)).toBeNull();
  });
  it('자바스크립트 실행 전 HTML에도 실제 게임과 주요 링크가 있다', () => {
    const html = renderToString(<LocaleProvider locale="en"><SiteShell><Home /></SiteShell></LocaleProvider>);
    expect(html).toContain('Hades');
    expect(html).toContain('href="/en/steam/choice"');
    expect(html).toContain('href="/en/steam/similar"');
    expect(html).toContain('href="/en/library"');
  });
});
