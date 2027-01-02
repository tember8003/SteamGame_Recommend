import { Lines } from './Charts';
import type { Daily, OperationsDay } from './types';
import { shortDate } from './format';

export default function TrendChart({ days, daily }: { days: Daily[]; daily?: OperationsDay[] }) {
  const calls = new Map(daily?.map(day => [day.date, day.aiCalls]));
  const series = [
    { name: '방문자', data: days.map(day => day.visitors) },
    { name: '테스트 완료', data: days.map(day => day.testCompletes) },
    { name: '분석 완료', data: days.map(day => day.libraryCompletes) },
  ];
  if (days.every(day => calls.has(day.date))) {
    series.push({ name: 'AI 호출', data: days.map(day => calls.get(day.date)!) });
  }
  return <Lines dates={days.map(day => shortDate(day.date))} series={series} />;
}

export function exportDays(days: Daily[]) {
  const rows = days.map(d => [d.date, d.visitors, d.testCompletes, d.libraryCompletes].join(','));
  const csv = ['\uFEFF날짜,방문자,테스트 완료,분석 완료', ...rows].join('\r\n');
  const url = URL.createObjectURL(new Blob([csv], { type: 'text/csv;charset=utf-8' }));
  const link = document.createElement('a');
  link.href = url;
  link.download = 'playalike-' + days[0].date + '-' + days[days.length - 1].date + '.csv';
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}
