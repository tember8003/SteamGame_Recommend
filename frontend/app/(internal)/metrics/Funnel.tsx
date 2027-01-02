import BarList from './BarList';
import { pct, stepLabel } from './format';
import type { Step } from './types';

// 첫 단계(방문) 대비 비율을 함께 보여 준다
export default function Funnel({ title, steps }: { title: string; steps: Step[] }) {
  const first = steps[0]?.visitors ?? 0;
  const drops = steps.slice(1).map((step, i) => steps[i].visitors - step.visitors);
  const largest = Math.max(0, ...drops);
  const index = drops.indexOf(largest);
  return (
    <section aria-label={title}>
      <h2>{title}</h2>
      <BarList ariaLabel={`${title} 단계`} items={steps.map((s, i) => ({
        label: stepLabel(s.step), value: s.visitors, note: i === 0 ? undefined : pct(s.visitors, first),
      }))} />
      {largest > 0 && <p role="note">가장 큰 감소　{stepLabel(steps[index].step)} → {stepLabel(steps[index + 1].step)}　−{largest}명</p>}
    </section>
  );
}
