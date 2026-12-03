import styles from './dashboard.module.css';
import { clientErrorKindLabel, formatKstShort, num, truncate } from './format';
import type { OpsClientErrors } from './types';

// 메시지는 표 칸이 넘치지 않을 만큼만 보여 주고 전체는 title 에 둔다
const MESSAGE_MAX = 60;

// 서버, 오류 영역의 브라우저 오류 칸이다, 서버 로그에는 남지 않는 사용자 화면의 스크립트 오류와 CSP 위반을 본다
export default function ClientErrorsCard({ clientErrors }: { clientErrors: OpsClientErrors }) {
  return (
    <section className={styles.card} aria-label="브라우저 오류">
      <h3>브라우저 오류</h3>
      {/* recent 는 지금 시간 칸과 바로 앞 칸의 합이라 실제 범위는 1~2시간이다 */}
      <p className={styles.note}>최근 2시간 이내 {num(clientErrors.recent)}회</p>
      {clientErrors.rows.length === 0 ? (
        <p className={styles.note}>7일 동안 브라우저 오류가 없습니다</p>
      ) : (
        // lastHour 는 시간 칸의 시작 시각이다, 12:00 은 12:00~13:00 사이에 났다는 뜻이라 머리글에 시간대라고 적는다
        <table className={`${styles.table} ${styles.textTable}`}>
          <thead><tr><th>종류</th><th>페이지</th><th>메시지</th><th>7일</th><th>마지막 시간대</th></tr></thead>
          <tbody>
            {clientErrors.rows.map(e => (
              <tr key={`${e.kind}/${e.page}/${e.message}`}>
                <td className={styles.nowrap} title={e.kind}>{clientErrorKindLabel(e.kind)}</td>
                <td className={styles.wrap}>{e.page}</td>
                <td className={styles.wrap} title={e.message}>{truncate(e.message, MESSAGE_MAX)}</td>
                <td>{num(e.count)}</td>
                <td className={styles.nowrap}>{formatKstShort(e.lastHour)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </section>
  );
}
