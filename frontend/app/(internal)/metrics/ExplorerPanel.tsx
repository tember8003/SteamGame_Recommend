import { useState } from 'react';
import { Chart } from './Charts';
import { Coverage } from './Operations';
import TagNetwork from './TagNetwork';
import { contextLabel, eventTypeLabel, featureLabel, formatKstShort, num, pct, sourceLabel, stepLabel } from './format';
import type { CodeCount, Explorer, Flow, Reaction, Status } from './types';
import styles from './dashboard.module.css';

const feature = (code: string) => code === 'UNSELECTED' ? '미선택' : featureLabel(code);
const outcome = (code: string) => code === 'UNOBSERVED' ? '미관측' : stepLabel(code);

function flowGraph(rows: Flow[]) {
  const nodes = new Map<string, string>();
  const links = new Map<string, { source: string; target: string; value: number }>();
  function connect(source: string, target: string, count: number) {
    const key = JSON.stringify([source, target]);
    const link = links.get(key);
    if (link) link.value += count;
    else links.set(key, { source, target, value: count });
  }
  for (const row of rows) {
    const start = 'source/' + row.source;
    const middle = 'feature/' + row.feature;
    const end = 'outcome/' + row.outcome;
    nodes.set(start, sourceLabel(row.source));
    nodes.set(middle, feature(row.feature));
    nodes.set(end, outcome(row.outcome));
    connect(start, middle, row.visitors);
    connect(middle, end, row.visitors);
  }
  return {
    data: [...nodes].map(([name, label]) => ({ name, label: { formatter: () => label } })),
    links: [...links.values()],
  };
}

function Journey({ flows }: { flows: Flow[] }) {
  const [selectedOnly, setSelectedOnly] = useState(false);
  const rows = flows.filter(row => !selectedOnly || row.feature !== 'UNSELECTED');
  const visitors = rows.reduce((sum, row) => sum + row.visitors, 0);
  const graph = flowGraph(rows);
  return <section className={styles.card}>
    <div className={styles.statusHeader}>
      <h2>방문자의 첫 선택과 반응</h2>
      <label><input type="checkbox" checked={selectedOnly} onChange={e => setSelectedOnly(e.target.checked)} /> 기능 선택자만</label>
    </div>
    <p className={styles.note}>기간 내 첫 방문과 첫 선택 기준입니다. 미관측은 연결할 완료 또는 공유 기록이 없는 경우입니다.</p>
    {!visitors ? <p>해당 방문 기록이 없습니다</p> : <>
      <div className={styles.flowScroll}>
        <div style={{ minWidth: 290, height: Math.max(260, graph.data.length * 24) }}>
          <Chart label="유입원별 기능 선택과 반응 흐름" option={{
            tooltip: { show: false },
            series: [{ type: 'sankey', ...graph, nodeWidth: 12, nodeGap: 24, left: 6, right: 6, top: 22, bottom: 22,
              label: { color: '#fff', textBorderColor: '#1a1a19', textBorderWidth: 3 },
              levels: [{ depth: 2, label: { position: 'left' } }],
              lineStyle: { color: 'gradient', opacity: 0.42 }, emphasis: { focus: 'adjacency' }, draggable: false }],
          }} />
        </div>
      </div>
      <details><summary>방문자 {num(visitors)}명</summary>
        <table className={styles.table}><thead><tr><th>유입원</th><th>첫 선택</th><th>반응</th><th>방문자</th></tr></thead>
          <tbody>{rows.map((row, i) => <tr key={i}><td>{sourceLabel(row.source)}</td><td>{feature(row.feature)}</td>
            <td>{outcome(row.outcome)}</td><td>{num(row.visitors)}</td></tr>)}</tbody>
        </table>
      </details>
    </>}
  </section>;
}

const metrics = { impressions: '노출 수', likes: '좋아요율', clicks: '클릭률' } as const;
type Metric = keyof typeof metrics;

function Matrix({ rows }: { rows: Reaction[] }) {
  const [metric, setMetric] = useState<Metric>('impressions');
  const contexts = [...new Set(rows.map(row => row.context))];
  const sources = [...new Set(rows.map(row => row.source))].sort();
  const peak = Math.max(1, ...rows.map(row => row.impressions));
  return <section className={styles.card}>
    <div className={styles.statusHeader}>
      <h2>추천 경로와 엔진</h2>
      <div className={styles.ranges} role="group" aria-label="반응 지표">
        {(Object.keys(metrics) as Metric[]).map(key =>
          <button key={key} aria-pressed={metric === key} onClick={() => setMetric(key)}>{metrics[key]}</button>)}
      </div>
    </div>
    {!rows.length ? <p>추천 노출 기록이 없습니다</p> : <>
      <table className={styles.table} aria-label="추천 경로별 엔진 반응">
        <thead><tr><th>추천 경로</th>{sources.map(s => <th key={s}>{s === 'UNKNOWN' ? '출처 미기록' : s}</th>)}</tr></thead>
        <tbody>{contexts.map(context => <tr key={context}>
          <td>{contextLabel(context)}</td>
          {sources.map(source => {
            const row = rows.find(r => r.context === context && r.source === source);
            if (!row?.impressions) return <td key={source}>—</td>;
            const value = row[metric];
            const scale = metric === 'impressions' ? peak : row.impressions;
            return <td key={source} style={{ backgroundColor: 'rgba(57,135,229,' + (0.07 + 0.65 * Math.sqrt(value / scale)) + ')' }}>
              {metric === 'impressions' ? num(value) : pct(value, scale)}
              {metric !== 'impressions' && <small className={styles.cellCount}>{num(value)} / {num(scale)}</small>}
            </td>;
          })}
        </tr>)}</tbody>
      </table>
      <p className={styles.note}>— 표시는 노출 기록이 없는 조합입니다. 같은 브라우저, 게임, 경로의 직전 노출에 반응을 한 번씩 연결했습니다.</p>
    </>}
  </section>;
}

const axes = [
  ['EG', '탐험', '성장'], ['NM', '서사', '시스템'], ['HC', '도전', '여유'], ['SP', '솔로', '파티'],
];

function Taste({ types }: { types: CodeCount[] }) {
  const valid = types.filter(t => /^[EG][NM][HC][SP]$/.test(t.code));
  const total = valid.reduce((sum, t) => sum + t.count, 0);
  const values = axes.map(([letters], i) => valid.reduce((n, t) => n + (t.code[i] === letters[0] ? t.count : 0), 0));
  return <section className={styles.card}>
    <h2>취향 테스트 결과</h2>
    {!total ? <p>완료 기록이 없습니다</p> : <>
      <Chart label="취향 테스트 4축 분포" option={{
        tooltip: { show: false },
        radar: { radius: '57%', splitNumber: 4, splitArea: { show: false }, axisName: { color: '#eee' },
          splitLine: { lineStyle: { color: '#494946' } }, axisLine: { lineStyle: { color: '#494946' } },
          indicator: axes.map(([, name], i) => ({ name: name + ' ' + pct(values[i], total), max: total })) },
        series: [{ type: 'radar', data: [{ value: values }], areaStyle: { opacity: 0.25 } }],
      }} />
      <p className={styles.note}>유형 결과 {num(total)}건 중 각 성향의 비율</p>
      <dl className={styles.statusList}>{axes.map(([id, a, b], i) =>
        <div key={id}><dt>{a} {pct(values[i], total)}</dt><dd>{b} {pct(total - values[i], total)}</dd></div>)}</dl>
    </>}
  </section>;
}

function Activity({ status }: { status: Status }) {
  const events = status.recentEvents.map(e => ({
    at: e.at, label: eventTypeLabel(e.type, e.channel),
    detail: e.ref && e.type === 'FEATURE_SELECT' ? featureLabel(e.ref) : e.ref,
  }));
  const errors = status.errors.recent.map(e => ({ at: e.at, label: e.status + ' ' + e.errorCode, detail: e.route }));
  const rows = [...events, ...errors].sort((a, b) => Date.parse(b.at) - Date.parse(a.at)).slice(0, 10);
  return <section className={styles.card} aria-label="최근 활동">
    <h2>최근 활동</h2>
    <p className={styles.note}>조회 시점의 최신 이벤트와 서버 오류입니다.</p>
    {!rows.length ? <p>기록 없음</p> : <ol className={styles.events}>{rows.map((r, i) =>
      <li key={i}><time dateTime={r.at}>{formatKstShort(r.at)}</time><span>{r.label} {r.detail}</span></li>)}</ol>}
  </section>;
}

export default function ExplorerPanel({ data, types, status, statusError }: {
  data: Explorer; types: CodeCount[]; status: Status | null; statusError: string | null;
}) {
  return <>
    <TagNetwork pairs={data.tags} />
    <Journey flows={data.flows} />
    <Matrix rows={data.matrix} />
    <div className={styles.two}>
      <Taste types={types} />
      {statusError ? <p role="alert">{statusError}</p> : status && <Activity status={status} />}
    </div>
    <Coverage catalog={data.catalog} />
  </>;
}
