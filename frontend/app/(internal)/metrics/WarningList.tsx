import styles from './dashboard.module.css';
import { warningText } from './format';
import type { CollectionWarning } from './types';

// 영역 맨 위에 그 영역의 경고를 보여 준다, 경고가 없으면 아무것도 그리지 않는다
// 경고가 없다는 문구를 두지 않는 이유는 개요 카드와 메뉴의 빨간 점이 이미 경고 유무를 알려 주기 때문이다
export default function WarningList({ title, warnings }: { title: string; warnings: CollectionWarning[] }) {
  if (warnings.length === 0) return null;
  return (
    <section className={styles.card} aria-label={title}>
      <h3>{title}</h3>
      <ul className={styles.warnings}>
        {warnings.map((w, i) => <li key={i}>{warningText(w)}</li>)}
      </ul>
    </section>
  );
}
