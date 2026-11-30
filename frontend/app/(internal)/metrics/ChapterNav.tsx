import { useEffect, useRef } from 'react';
import { CHAPTERS } from './chapters';
import type { ChapterId } from './chapters';
import styles from './dashboard.module.css';

// 넓은 화면에서는 왼쪽 메뉴, 좁은 화면에서는 위쪽 가로 탭으로 보인다(dashboard.module.css 의 미디어 쿼리)
// alerts 에 문구가 있는 영역에는 빨간 점을 찍는다, 점만으로는 화면 읽기 프로그램이 알 수 없어 문구를 숨은 글자로 같이 둔다
export default function ChapterNav({
  active, onSelect, alerts,
}: { active: ChapterId; onSelect: (id: ChapterId) => void; alerts: Partial<Record<ChapterId, string>> }) {
  const navRef = useRef<HTMLElement>(null);
  // 좁은 화면의 가로 탭에서 해시로 바로 연 영역이 탭 줄 밖에 있으면 보이지 않으므로 탭 줄만 옆으로 옮긴다
  // scrollIntoView 는 페이지까지 세로로 움직일 수 있어 쓰지 않고 탭 줄의 scrollLeft 만 바꾼다
  useEffect(() => {
    const nav = navRef.current;
    if (!nav || nav.scrollWidth <= nav.clientWidth) return;
    const current = nav.querySelector<HTMLElement>('[aria-current="page"]');
    if (current) nav.scrollLeft = current.offsetLeft - (nav.clientWidth - current.offsetWidth) / 2;
  }, [active]);

  return (
    <nav ref={navRef} aria-label="대시보드 영역" className={styles.chapterNav}>
      <ul>
        {CHAPTERS.map(c => {
          const alert = alerts[c.id];
          return (
            <li key={c.id}>
              <button type="button" data-chapter={c.id} aria-current={active === c.id ? 'page' : undefined} onClick={() => onSelect(c.id)}>
                {c.label}
                {alert ? (
                  <span className={styles.dot}><span className={styles.srOnly}>{alert}</span></span>
                ) : null}
              </button>
            </li>
          );
        })}
      </ul>
    </nav>
  );
}
