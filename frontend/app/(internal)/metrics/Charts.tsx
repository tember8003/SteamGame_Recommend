import { useEffect, useRef } from 'react';
import type { EChartsCoreOption, EChartsType } from 'echarts/core';
import { num, pct } from './format';
import styles from './dashboard.module.css';

const colors = ['#3987e5', '#e57d42', '#3fa56b', '#c6a1e4', '#d2626e', '#d9a23b'];
const textStyle = { color: '#c3c2b7', fontSize: 12, fontFamily: '"NEXON Lv1 Gothic", sans-serif' };
const grid = { left: 8, right: 12, top: 53, bottom: 6, outerBoundsMode: "same" };
const legend = { top: 0, left: 0, textStyle, icon: 'circle', itemWidth: 9, itemHeight: 9 };
const yAxis = {
  type: 'value', minInterval: 1, axisLabel: textStyle,
  splitLine: { lineStyle: { color: '#383835', type: 'dashed' } },
};

export function Chart({ label, option }: { label: string; option: EChartsCoreOption }) {
  const node = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const el = node.current;
    if (!el || !window.ResizeObserver || !el.clientWidth) return;
    let chart: EChartsType | undefined;
    let disposed = false;
    const observer = new ResizeObserver(() => chart?.resize());
    Promise.all([import('./chartEngine'), document.fonts.ready]).then(([{ init }]) => {
      if (disposed) return;
      chart = init(el);
      chart.setOption({
        color: colors, animation: false, textStyle,
        tooltip: { trigger: 'axis', renderMode: 'richText', confine: true, backgroundColor: '#1a1a19' },
        ...option,
      });
      observer.observe(el);
    }).catch(() => {
      if (!disposed) el.textContent = '차트를 불러오지 못했습니다';
    });
    return () => {
      disposed = true;
      observer.disconnect();
      chart?.dispose();
    };
  }, [option]);
  return <div className={styles.plot} ref={node} role="img" aria-label={label} />;
}

export function Lines({ dates, series }: { dates: string[]; series: { name: string; data: number[] }[] }) {
  return <Chart label="방문과 완료 추이" option={{
    grid, legend, yAxis,
    xAxis: { type: 'category', data: dates, boundaryGap: false, axisLabel: { ...textStyle, hideOverlap: true },
      axisLine: { lineStyle: { color: '#383835' } } },
    series: series.map((s, i) => ({
      ...s, type: 'line', showSymbol: dates.length <= 15, symbol: 'circle', symbolSize: 6,
      lineStyle: { width: 2 }, areaStyle: i === 0 ? { opacity: 0.1 } : undefined,
    })),
  }} />;
}

export function Donut({ title, items }: { title: string; items: { name: string; value: number }[] }) {
  const rows = items.filter(i => i.value > 0).sort((a, b) => b.value - a.value);
  const total = rows.reduce((sum, item) => sum + item.value, 0);
  const slices = rows.length <= 6 ? rows : [...rows.slice(0, 5),
    { name: '나머지 합계', value: rows.slice(5).reduce((n, r) => n + r.value, 0) }];
  return <section className={styles.card} aria-label={title}>
    <h2>{title}</h2>
    {!total ? <p className={styles.note}>기록 없음</p> : <div className={styles.donut}>
      <div className={styles.ring}>
        <Chart label={title + ' 차트'} option={{
          tooltip: { trigger: 'item', renderMode: 'richText', confine: true },
          series: [{ type: 'pie', radius: ['68%', '88%'], padAngle: 2, label: { show: false }, data: slices }],
        }} />
        <strong>{num(total)}</strong>
      </div>
      <ul>{slices.map((s, i) => <li key={i}>
        <i style={{ background: colors[i] }} /><span>{s.name}</span><b>{pct(s.value, total)}</b>
      </li>)}</ul>
    </div>}
  </section>;
}

export function Exposures({ labels, impressions, clicks }: {
  labels: string[]; impressions: number[]; clicks: number[];
}) {
  return <Chart label="경로별 노출과 클릭" option={{
    grid, legend, yAxis,
    xAxis: { type: 'category', data: labels, axisLabel: { ...textStyle, hideOverlap: true } },
    series: [
      { name: '노출', type: 'bar', data: impressions, barMaxWidth: 38, itemStyle: { color: '#3987e5', borderRadius: [4, 4, 0, 0] } },
      { name: '클릭', type: 'bar', data: clicks, barMaxWidth: 38, itemStyle: { color: colors[1], borderRadius: [4, 4, 0, 0] } },
    ],
  }} />;
}

export function Balance({ labels, positive, negative, names }: {
  labels: string[]; positive: number[]; negative: number[]; names: [string, string];
}) {
  if (![...positive, ...negative].some(Boolean)) return <p className={styles.note}>기록 없음</p>;
  return <Chart label={names.join(' 및 ') + ' 비교'} option={{
    grid, legend, yAxis: { ...yAxis, axisLabel: { ...textStyle, formatter: (v: number) => num(Math.abs(v)) } },
    xAxis: { type: 'category', data: labels, axisLabel: { ...textStyle, hideOverlap: true } },
    tooltip: { trigger: 'axis', renderMode: 'richText', confine: true, valueFormatter: (v: number) => num(Math.abs(v)) },
    series: [positive, negative.map(v => -v)].map((data, i) => ({
      type: 'bar', name: names[i], stack: 'balance', barMaxWidth: 34, data,
      itemStyle: { color: i ? '#d03b3b' : colors[2] },
    })),
  }} />;
}
