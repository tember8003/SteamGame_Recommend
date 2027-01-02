import { apiUrl } from '@/lib/api';
import type { Comparison, Dashboard, Engine, Explorer, GameHit, Range, Ranking, Relationship, Status } from './types';

export class DashboardAuthError extends Error {}

async function metrics<T>(token: string, path: string): Promise<T> {
  const res = await fetch(apiUrl('/api/metrics/' + path), {
    headers: { 'X-Metrics-Token': token },
    cache: 'no-store',
  });
  if (res.status === 401) throw new DashboardAuthError('unauthorized');
  if (!res.ok) throw new Error('Metrics request failed: ' + res.status);
  return res.json() as Promise<T>;
}

export const fetchDashboard = (token: string, range: Range) => metrics<Dashboard>(token, 'dashboard?range=' + range);
export const fetchStatus = (token: string) => metrics<Status>(token, 'status');
export const fetchExplorer = (token: string, range: Range) => metrics<Explorer>(token, 'explorer?range=' + range);

export const searchGames = (token: string, query: string) =>
  metrics<GameHit[]>(token, 'games/search?q=' + encodeURIComponent(query));
export const compareGames = (token: string, appid: number) =>
  metrics<Comparison>(token, 'games/' + appid + '/compare');
export const inspectPair = (token: string, seed: number, target: number) =>
  metrics<Relationship>(token, 'games/' + seed + '/relationship/' + target);
export const expandGame = (token: string, appid: number, engine: Engine) =>
  metrics<Ranking>(token, 'games/' + appid + '/neighbors?engine=' + engine);
