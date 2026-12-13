"use client";
import Link from 'next/link';
import { usePathname } from 'next/navigation';
import { useLocale } from '@/lib/i18n/LocaleProvider';
import { localeHref } from '@/lib/i18n/routing';
import styles from './SiteShell.module.css';
import { recordTasteEvent } from '@/lib/taste/api';
import { REVIEW_GUESS_PATH, REVIEW_GUESS_PUBLIC } from '@/lib/features';

const groups = [
  { label: ['게임 탐색', 'DISCOVER'], links: [
    ['/', '둘러보기', 'Browse', 'grid'],
    ['/steam/similar', '비슷한 게임 찾기', 'Similar games', 'search'],
    ['/steam/input', 'AI 문장 추천', 'Describe a game', 'spark'],
    ['/steam/match', '조건 맞춤 추천', 'Find your match', 'filter'],
    ['/steam/random', '태그 랜덤', 'Tag shuffle', 'tag'],
    ['/steam/graph', '유사도 그래프', 'Similarity map', 'graph'],
  ] },
  { label: ['나의 취향', 'YOUR PLAYSTYLE'], links: [
    ['/taste/test', '취향 테스트', 'Taste test', 'note'],
    ['/taste', '게이머 도감', 'Player atlas', 'book'],
    ['/library', '라이브러리 분석', 'Library report', 'chart'],
    ['/steam/profile', '보유 게임으로 추천', 'From your library', 'game'],
    ['/steam/recent', '최근 플레이로 추천', 'Recently played', 'clock'],
  ] },
  { label: ['잠깐 쉬어가기', 'TAKE A BREAK'], links: [
    ['/steam/choice', '게임 월드컵', 'Game tournament', 'cup'],
    ...(REVIEW_GUESS_PUBLIC ? [[REVIEW_GUESS_PATH, '리뷰 맞히기', 'Guess the review', 'game']] : []),
  ] },
];
const paths: Record<string, string> = {
  grid: 'M3 3h7v7H3z M14 3h7v7h-7z M3 14h7v7H3z M14 14h7v7h-7z',
  search: 'M21 21l-5-5 M18 10a8 8 0 1 1-16 0 8 8 0 0 1 16 0',
  spark: 'm12 2 3 7 7 3-7 3-3 7-3-7-7-3 7-3z',
  filter: 'M3 6h18 M3 12h18 M3 18h18 M7 3v6 M17 9v6 M9 15v6',
  tag: 'M3 3h9l9 9-9 9-9-9z M7 7h.01',
  graph: 'M8.5 10 5.2 5.6 M12 10.5l5.3-5.2 M12 13.5l5.3 5.2 M12.5 12a2.5 2.5 0 1 1-5 0 2.5 2.5 0 0 1 5 0 M6 4a2 2 0 1 1-4 0 2 2 0 0 1 4 0 M21 4a2 2 0 1 1-4 0 2 2 0 0 1 4 0 M21 20a2 2 0 1 1-4 0 2 2 0 0 1 4 0',
  note: 'M7 3h10v3H7z M5 5H3v17h18V5h-2 M7 11h10 M7 16h7',
  book: 'M12 5v16 M12 5C7 1 2 3 2 3v16s5-2 10 2c5-4 10-2 10-2V3s-5-2-10 2',
  chart: 'M3 21V12h4v9 M10 21V7h4v14 M17 21V3h4v18',
  game: 'M7 7h10c5 0 7 14 3 14l-5-4H9l-5 4C0 21 2 7 7 7z M7 10v6 M4 13h6 M16 12h.01 M19 15h.01',
  clock: 'M22 12a10 10 0 1 1-20 0 10 10 0 0 1 20 0 M12 6v6l4 2',
  cup: 'M7 3h10v7a5 5 0 0 1-10 0z M7 5H3v4c0 3 4 4 4 4 M17 5h4v4c0 3-4 4-4 4 M12 15v6 M7 21h10',
};
export function NavIcon({ name }: { name: string }) {
  return <svg width="19" height="19" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d={paths[name] || paths.grid} /></svg>;
}
export default function Sidebar({ onNavigate }: { onNavigate?: () => void }) {
  const locale = useLocale();
  const pathname = usePathname();
  const ko = locale === 'ko';
  return <nav aria-label={ko ? '전체 기능' : 'All features'} className={styles.nav}>
    {groups.map(group => <section key={group.label[0]}>
      <h2>{group.label[ko ? 0 : 1]}</h2>
      {group.links.map(([path, kr, en, icon]) => {
        const href = localeHref(locale, path);
        const active = path === '/taste' ? pathname === href || (pathname?.startsWith(href + '/') && !pathname?.startsWith(href + '/test')) : pathname === href;
        return <Link key={path} href={href} aria-current={active ? 'page' : undefined} onClick={() => {
          if (path === '/taste/test') recordTasteEvent('FEATURE_SELECT', 'TASTE');
          else if (path === '/library' || path === '/steam/profile' || path === '/steam/recent') recordTasteEvent('FEATURE_SELECT', 'LIBRARY');
          else if (['/steam/similar', '/steam/input', '/steam/random', '/steam/match', '/steam/graph'].includes(path)) recordTasteEvent('FEATURE_SELECT', 'SIMILAR');
          onNavigate?.();
        }}><span className={styles.navIcon}>{active ? <span aria-hidden="true">▶</span> : <NavIcon name={icon} />}</span><span>{ko ? kr : en}</span></Link>;
      })}
    </section>)}
    <p className={styles.shopNote}><span />{ko ? '오늘도 좋은 게임 한 편' : 'Find something worth playing'}</p>
    <Link className={styles.allFeatures} href={localeHref(locale, '/steam')} onClick={onNavigate}>{ko ? '모든 기능 보기' : 'All features'} ↗</Link>
  </nav>;
}
