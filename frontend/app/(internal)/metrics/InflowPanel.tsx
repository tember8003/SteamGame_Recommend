import styles from './dashboard.module.css';
import { num, pct, sourceLabel } from './format';
import type { Inflow } from './types';

// 유입 영역이다, 홍보 글(레딧 등)이 사람을 데려왔는지와 그 사람들이 끝까지 썼는지를 함께 본다
// inflow 가 없으면 유입 기록이 생기기 전의 백엔드라서, 빈 표 대신 그 사실을 알린다
export default function InflowPanel({ inflow }: { inflow: Inflow | null | undefined }) {
  if (!inflow) {
    return <p className={styles.note}>서버가 유입 기록을 보내지 않았습니다</p>;
  }
  return (
    <>
      <section className={styles.card} aria-label="유입원별">
        <h2>유입원별</h2>
        {inflow.sources.length === 0 ? (
          <p className={styles.note}>이 기간에 기록된 유입이 없습니다</p>
        ) : (
          <table className={styles.table}>
            <thead><tr><th>유입원</th><th>방문</th><th>기능 선택</th><th>완료</th><th>완료율</th></tr></thead>
            <tbody>
              {inflow.sources.map(s => (
                <tr key={s.source}>
                  <td title={s.source}>{sourceLabel(s.source)}</td>
                  <td>{num(s.visitors)}</td>
                  <td>{num(s.selected)}</td>
                  <td>{num(s.completed)}</td>
                  <td>{pct(s.completed, s.visitors)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
        <p className={styles.note}>
          사람 수입니다. 한 사람은 기간 안의 첫 방문 유입원으로 셉니다. 기록 전은 유입원을 남기기 전의 방문입니다
        </p>
      </section>

      <section className={styles.card} aria-label="캠페인별">
        <h2>캠페인별</h2>
        {inflow.campaigns.length === 0 ? (
          <p className={styles.note}>캠페인 꼬리표가 붙은 방문이 없습니다</p>
        ) : (
          <table className={styles.table}>
            <thead><tr><th>캠페인</th><th>유입원</th><th>방문</th></tr></thead>
            <tbody>
              {inflow.campaigns.map(c => (
                <tr key={`${c.source}/${c.campaign}`}>
                  <td>{c.campaign}</td>
                  <td title={c.source}>{sourceLabel(c.source)}</td>
                  <td>{num(c.visitors)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
        {/* 캠페인 표는 첫 방문 기준이 아니어서 한 사람이 여러 캠페인에 들어갈 수 있다, 유입원별 표와 숫자가 맞지 않을 수 있음 */}
        <p className={styles.note}>
          그 캠페인 링크로 들어온 사람 수입니다(상위 20개). 첫 방문이 아니어도 세므로 유입원별 표와 합이 다를 수 있습니다.
          캠페인은 링크의 utm_campaign 꼬리표입니다
        </p>
      </section>
    </>
  );
}
