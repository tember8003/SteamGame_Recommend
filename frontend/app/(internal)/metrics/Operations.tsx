import { Balance, Donut, Exposures } from './Charts';
import { aiProviderLabel, contextLabel, featureLabel, num, pct, sourceLabel } from './format';
import type { AiRow, Dashboard, Explorer } from './types';
import styles from './dashboard.module.css';
import TrendChart from './TrendChart';

export function Reactions({ data }: { data: Dashboard }) {
  const rows = data.recommendations.contexts;
  const labels = rows.map(r => contextLabel(r.context));
  if (!rows.some(r => r.up || r.down) && rows.some(r => r.impressions || r.click)) {
    return <>
      <Exposures labels={labels} impressions={rows.map(r => r.impressions)} clicks={rows.map(r => r.click)} />
      <p className={styles.note}>좋아요와 싫어요 기록 없음</p>
    </>;
  }
  return <Balance labels={labels} names={['좋아요', '싫어요']}
    positive={rows.map(r => r.up)} negative={rows.map(r => r.down)} />;
}

export function AiCharts({ rows }: { rows: AiRow[] }) {
  const providers = new Map<string, { ok: number; failed: number }>();
  for (const row of rows) {
    if (['miss', 'unusable', 'busy', 'quota', 'quota_error', 'circuit_open'].includes(row.outcome)) continue;
    const counts = providers.get(row.provider) ?? { ok: 0, failed: 0 };
    if (row.outcome === 'ok' || row.outcome === 'hit') counts.ok += row.calls;
    else counts.failed += row.calls;
    providers.set(row.provider, counts);
  }
  const items = [...providers].map(([key, value]) => ({ name: aiProviderLabel(key), ...value }));
  return <div className={styles.two}>
    <Donut title="최근 7일 호출과 캐시 적중 비중" items={items.map(i => ({ name: i.name, value: i.ok + i.failed }))} />
    <section className={styles.card}><h2>최근 7일 처리 결과</h2>
      <Balance labels={items.map(i => i.name)} names={['성공 및 적중', '실패']}
        positive={items.map(i => i.ok)} negative={items.map(i => i.failed)} />
    </section>
  </div>;
}

export function OverviewCharts({ data, explorer }: { data: Dashboard; explorer: Explorer | null }) {
  const recommendations = data.recommendations;
  const likes = recommendations.contexts.reduce((sum, row) => sum + row.up, 0);
  return <>
    <div className={styles.analytics}>
      <section className={styles.card}>
        <h2>일별 방문과 완료</h2>
        <TrendChart days={data.trend} daily={explorer?.daily} />
      </section>
      <Donut title="기능 선택 비중" items={data.distribution.features.map(f => ({ name: featureLabel(f.code), value: f.count }))} />
      <section className={styles.card}>
        <h2>추천 경로별 반응 <small>노출 {num(recommendations.totalImpressions)}회 / 좋아요율 {pct(likes, recommendations.totalImpressions)}</small></h2>
        <Reactions data={data} />
      </section>
      <Donut title="유입원 비중" items={(data.inflow?.sources ?? []).map(r => ({ name: sourceLabel(r.source), value: r.visitors }))} />
    </div>
  </>;
}

export function Cohorts({ explorer }: { explorer: Explorer }) {
  return <section className={styles.card}>
    <h2>재방문 코호트</h2>
    {!explorer.cohorts.length ? <p className={styles.note}>기간 내 첫 방문 기록이 없습니다</p> :
      <div className={styles.heat}>
        <table className={styles.table} aria-label="첫 방문일별 재방문율">
          <thead><tr><th>첫 방문일</th><th>방문자</th><th>D1</th><th>D3</th><th>D7</th></tr></thead>
          <tbody>{explorer.cohorts.map(row => <tr key={row.date}>
            <td>{row.date}</td><td>{num(row.visitors)}</td>
            {[row.d1, row.d3, row.d7].map((value, i) => <td key={i}
              title={value === null ? '관찰 중' : num(value) + '명 / ' + num(row.visitors) + '명'}
              style={value === null ? undefined : { background: 'rgba(57,135,229,' + (0.07 + 0.62 * Math.sqrt(value / row.visitors)) + ')' }}>
              {value === null ? '—' : pct(value, row.visitors)}
            </td>)}
          </tr>)}</tbody>
        </table>
      </div>}
    <p className={styles.note}>첫 방문 후 해당 날짜에 다시 방문한 브라우저 비율입니다. — 표시는 관찰 중입니다.</p>
  </section>;
}

export function Coverage({ catalog }: { catalog: Explorer['catalog'] }) {
  const items = [
    ['Gemini', catalog.geminiCovered, catalog.mainGames],
    ['GNN', catalog.gnnCovered, catalog.gnnEligible],
    ['bge-m3', catalog.bgeM3Covered, catalog.mainGames + catalog.indieGames],
  ] as const;
  return <section className={styles.card}>
    <h2>벡터 커버리지 <small>메인 {num(catalog.mainGames)}개 / 인디 {num(catalog.indieGames)}개</small></h2>
    {items.map(([label, value, total]) => <div className={styles.coverage} key={label}>
      <span>{label}</span>{total ? <progress aria-label={label} value={value} max={total} /> : <span />}
      <span>{num(value)} / {num(total)} ({pct(value, total)})</span>
    </div>)}
  </section>;
}
