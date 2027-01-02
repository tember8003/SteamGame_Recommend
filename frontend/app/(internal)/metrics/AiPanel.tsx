import { AiCharts } from './Operations';
import styles from './dashboard.module.css';
import {
  aiOutcomeLabel, aiProviderLabel, aiPurposeLabel, circuitLabel, circuitStateLabel, num,
} from './format';
import type { AiRow, CollectionWarning, Ops } from './types';
import WarningList from './WarningList';

// 용도와 결과별 호출 표다, 오늘과 최근 7일이 같은 모양이라 함께 쓴다
function UsageTable({ label, rows }: { label: string; rows: AiRow[] }) {
  return (
    <section className={styles.card} aria-label={label}>
      <h3>{label}</h3>
      {rows.length === 0 ? (
        <p className={styles.note}>기록 없음</p>
      ) : (
        <table className={`${styles.table} ${styles.textTable}`}>
          <thead><tr><th>제공자</th><th>용도</th><th>결과</th><th>호출</th><th>사용량</th></tr></thead>
          <tbody>
            {rows.map(r => (
              <tr key={`${r.provider}/${r.purpose}/${r.outcome}`}>
                <td className={styles.nowrap} title={r.provider}>{aiProviderLabel(r.provider)}</td>
                <td title={r.purpose}>{aiPurposeLabel(r.purpose)}</td>
                <td title={r.outcome}>{aiOutcomeLabel(r.outcome)}</td>
                <td>{num(r.calls)}</td>
                <td>{num(r.units)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </section>
  );
}

// AI 사용량 영역이다, 무료 한도를 넘기면 분위기 검색 같은 기능이 하루 종일 실패하므로 한도 대비 사용률을 먼저 보여 준다
// warnings 에는 AI 경고(AI_QUOTA_NEAR, AI_SPIKE)만 들어온다
export default function AiPanel({ ops, warnings }: { ops: Ops | null | undefined; warnings: CollectionWarning[] }) {
  return (
    <>
      <WarningList title="AI 경고" warnings={warnings} />

      {!ops ? (
        <p className={styles.note}>서버가 운영 지표를 보내지 않았습니다</p>
      ) : (
        <>
          <AiCharts rows={ops.ai.week} />
          <div className={styles.two}>
            <section className={styles.card} aria-label="제공자별 오늘">
              <h3>제공자별 오늘</h3>
              <p className={styles.note}>무료 한도가 초기화되는 태평양 시간 날짜로 셉니다</p>
              <table className={`${styles.table} ${styles.textTable}`}>
                <thead><tr><th>제공자</th><th>오늘 호출</th><th>일일 한도</th><th>사용률</th></tr></thead>
                <tbody>
                  {ops.ai.providers.map(p => (
                    <tr key={p.provider}>
                      <td className={styles.nowrap} title={p.provider}>{aiProviderLabel(p.provider)}</td>
                      <td>{num(p.callsToday)}</td>
                      <td>{p.dailyLimit === null ? '-' : num(p.dailyLimit)}</td>
                      <td>{p.usedPercent !== null && <progress aria-label={p.provider + ' 한도'} value={p.usedPercent} max={100} />}
                        {p.usedPercent === null ? '설정 안 함' : `${p.usedPercent}%`}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </section>

            <section className={styles.card} aria-label="서킷 상태">
              <h3>서킷 상태</h3>
              <p className={styles.note}>차단이면 그 제공자를 부르지 않고 대체 경로로 넘깁니다</p>
              <dl className={styles.statusList}>
                {ops.ai.circuits.map(c => (
                  <div key={c.name}>
                    <dt title={c.name}>{circuitLabel(c.name)}</dt>
                    <dd title={c.state}>{circuitStateLabel(c.state)}</dd>
                  </div>
                ))}
              </dl>
            </section>
          </div>

          <UsageTable label="오늘 호출" rows={ops.ai.today} />
          <UsageTable label="최근 7일 호출" rows={ops.ai.week} />
          <p className={styles.note}>
            오늘 호출은 한국 날짜로 셉니다. 사용량은 채팅이면 토큰 수, 임베딩이면 보낸 글 수입니다. 캐시는 조건 파싱 결과를 다시 쓴 횟수입니다
          </p>
        </>
      )}
    </>
  );
}
