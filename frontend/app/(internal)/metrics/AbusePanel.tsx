import styles from './dashboard.module.css';
import { num, rejectStatusLabel } from './format';
import type { CollectionWarning, Ops } from './types';
import WarningList from './WarningList';

// 남용 보안 영역이다, 어느 경로가 막히는지와 같은 곳에서 반복해 걸리는 요청이 있는지를 본다
// warnings 에는 차단 요청 경고(ABUSE_SPIKE)만 들어온다
export default function AbusePanel({ ops, warnings }: { ops: Ops | null | undefined; warnings: CollectionWarning[] }) {
  return (
    <>
      <WarningList title="남용 경고" warnings={warnings} />

      {!ops ? (
        <p className={styles.note}>서버가 운영 지표를 보내지 않았습니다</p>
      ) : (
        <div className={styles.two}>
          <section className={styles.card} aria-label="경로별 거부 요청">
            <h3>경로별 거부 요청</h3>
            <p className={styles.note}>400, 401, 403, 413, 429 를 셉니다. 오늘은 한국 날짜 기준입니다</p>
            {ops.rejects.routes.length === 0 ? (
              <p className={styles.note}>7일 동안 거부한 요청이 없습니다</p>
            ) : (
              <table className={`${styles.table} ${styles.textTable}`}>
                <thead><tr><th>경로</th><th>상태</th><th>오늘</th><th>7일</th></tr></thead>
                <tbody>
                  {ops.rejects.routes.map(r => (
                    <tr key={`${r.route}/${r.status}`}>
                      <td className={styles.wrap}>{r.route}</td>
                      <td className={styles.nowrap}>{rejectStatusLabel(r.status)}</td>
                      <td>{num(r.today)}</td>
                      <td>{num(r.week)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </section>

          {/* 백엔드 RejectIpTracker 는 오늘(한국 날짜) 하루치만 메모리에 두고 403 과 429 만 센다, 옆의 7일 표와 범위가 다르다 */}
          <section className={styles.card} aria-label="오늘 많이 차단된 IP">
            <h3>오늘 많이 차단된 IP</h3>
            <p className={styles.note}>
              오늘 하루(한국 날짜) 403 과 429 만 셉니다. IP 원문이 아니라 날마다 바뀌는 해시이고, 서버를 다시 띄우면 처음부터 셉니다
            </p>
            {ops.rejects.topIps.length === 0 ? (
              <p className={styles.note}>기록 없음</p>
            ) : (
              <table className={`${styles.table} ${styles.textTable}`}>
                <thead><tr><th>IP 해시</th><th>횟수</th></tr></thead>
                <tbody>
                  {ops.rejects.topIps.map(ip => (
                    <tr key={ip.ipHash}><td>{ip.ipHash}</td><td>{num(ip.count)}</td></tr>
                  ))}
                </tbody>
              </table>
            )}
          </section>
        </div>
      )}
    </>
  );
}
