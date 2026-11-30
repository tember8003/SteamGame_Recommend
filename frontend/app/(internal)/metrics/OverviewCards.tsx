import type { ChapterId } from './chapters';
import { errorTotals, formatKst, num, shortRevision } from './format';
import type { Dashboard, Status } from './types';
import styles from './dashboard.module.css';

type Tone = 'bad' | 'warn' | 'good' | 'neutral';

function StatCard({ testId, tone, label, value, sub, onClick }: {
  testId: string; tone: Tone; label: string; value: string; sub: string; onClick: () => void;
}) {
  return (
    <button type="button" className={styles.statCard} data-tone={tone} data-testid={testId} onClick={onClick}>
      <span className={styles.statLabel}>{label}</span>
      <strong className={styles.statValue}>{value}</strong>
      <span className={styles.statSub}>{sub}</span>
    </button>
  );
}

// 숫자가 아직 없을 때의 아랫줄 문구, 대시보드와 운영 상태는 따로 불러와 한쪽만 실패할 수 있으므로 카드마다 따로 정한다
function pendingSub(loading: boolean, error: string | null) {
  if (error) return '불러오지 못함';
  if (loading) return '불러오는 중';
  return '-';
}

// 경고 수 카드의 색과 아랫줄, 아직 숫자가 없으면 회색으로 두고 불러오는 상태를 보인다
function warningsCard(warnings: number | null, pending: string): { tone: Tone; sub: string } {
  if (warnings === null) return { tone: 'neutral', sub: pending };
  if (warnings > 0) return { tone: 'bad', sub: '수집 영역에서 확인' };
  return { tone: 'good', sub: '경고 없음' };
}

// 개요 맨 위의 상태 카드, 누르면 자세한 내용이 있는 영역으로 간다
export default function OverviewCards({
  dashboard, dashboardLoading, dashboardError, rangeLabel, status, statusLoading, statusError, onSelect,
}: {
  dashboard: Dashboard | null; dashboardLoading: boolean; dashboardError: string | null; rangeLabel: string;
  status: Status | null; statusLoading: boolean; statusError: string | null;
  onSelect: (id: ChapterId) => void;
}) {
  const statusPending = pendingSub(statusLoading, statusError);
  const warnings = status?.collection.warnings.length ?? null;
  const warningsView = warningsCard(warnings, statusPending);
  const errors = status ? errorTotals(status.errors.counts) : null;
  // 요약의 방문자 칸과 같은 값을 쓴다, 첫 단계(방문) 사람 수임
  const visitors = dashboard ? dashboard.funnels.taste[0]?.visitors ?? 0 : null;

  return (
    <section className={styles.statCards} aria-label="상태 카드">
      <StatCard
        testId="card-warnings" label="수집 경고"
        tone={warningsView.tone}
        value={warnings === null ? '-' : num(warnings)}
        sub={warningsView.sub}
        onClick={() => onSelect('collection')}
      />
      <StatCard
        testId="card-errors" label="최근 오류"
        tone={errors && errors.server > 0 ? 'warn' : 'neutral'}
        value={errors ? num(errors.total) : '-'}
        sub={errors ? `기동 이후, 5xx ${num(errors.server)}회` : statusPending}
        onClick={() => onSelect('server')}
      />
      <StatCard
        testId="card-visitors" label="방문자(명)" tone="neutral"
        value={visitors === null ? '-' : num(visitors)}
        sub={visitors === null ? pendingSub(dashboardLoading, dashboardError) : `${rangeLabel}, 브라우저 기준`}
        onClick={() => onSelect('visits')}
      />
      <StatCard
        testId="card-deploy" label="배포" tone="neutral"
        value={status ? shortRevision(status.server.revision) : '-'}
        sub={status ? `${formatKst(status.server.startedAt)} 기동` : statusPending}
        onClick={() => onSelect('server')}
      />
    </section>
  );
}
