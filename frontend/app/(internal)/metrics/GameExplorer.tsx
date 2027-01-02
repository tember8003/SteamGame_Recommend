import Image from 'next/image';
import { useEffect, useRef, useState } from 'react';
import { ringPositions } from '@/components/graph/graphLayout';
import { compareGames, DashboardAuthError, expandGame, inspectPair, searchGames } from './api';
import { num } from './format';
import type { Comparison, GameHit, Ranking, Relationship, SimilarGame } from './types';
import styles from './dashboard.module.css';
import ui from './games.module.css';

const labels = { GEMINI: 'Gemini', GNN: 'GNN', BGE_M3: 'bge-m3' };
const colors = { GEMINI: '#3987e5', GNN: '#3fa56b', BGE_M3: '#e57d42' };

function Cover({ game }: { game: GameHit }) {
  const [failed, setFailed] = useState(false);
  if (!game.image || failed) return <span className={ui.missing}>#{game.appid}</span>;
  return <Image unoptimized width={184} height={86} alt="" src={game.image}
    referrerPolicy="no-referrer" onError={() => setFailed(true)} />;
}

function Network({ seed, ranking, selected, select, explore }: {
  seed: GameHit; ranking: Ranking; selected: SimilarGame; select: (game: SimilarGame) => void;
  explore: (game: GameHit) => void;
}) {
  const graph = useRef<HTMLDivElement>(null);
  const [compact, setCompact] = useState(false);
  useEffect(() => {
    if (!graph.current || !window.ResizeObserver) return;
    const observer = new ResizeObserver(([entry]) => setCompact(entry.contentRect.width < 700));
    observer.observe(graph.current);
    return () => observer.disconnect();
  }, []);
  // 좁은 폭에서는 양옆으로 네 장씩 분산해 위아래 썸네일이 겹치지 않게 한다
  const positions = compact ? [
    { x: 50, y: 9 }, { x: 84, y: 19 }, { x: 84, y: 39 }, { x: 84, y: 61 }, { x: 84, y: 81 },
    { x: 50, y: 91 }, { x: 16, y: 81 }, { x: 16, y: 61 }, { x: 16, y: 39 }, { x: 16, y: 19 },
  ] : ringPositions({ x: 50, y: 50 }, ranking.games.length, 39);
  const color = colors[ranking.engine];
  return <div ref={graph} className={ui.graph} data-compact={compact} aria-label="연관 게임 그래프" role="group">
    <svg aria-hidden="true" width="100%" height="100%">
      {ranking.games.map((game, index) =>
        <line key={game.appid} x1="50%" y1="50%" x2={positions[index].x + '%'} y2={positions[index].y + '%'}
          stroke={color} strokeWidth={1 + Math.max(0, game.similarity) * 4}
          opacity={game.appid === selected.appid ? 1 : 0.35} />)}
    </svg>
    <div className={ui.center}><Cover game={seed} /><strong>{seed.name}</strong></div>
    {ranking.games.map((game, index) =>
      <button type="button" key={game.appid} aria-pressed={game.appid === selected.appid}
        title={game.name + ' / ' + game.similarity.toFixed(4)}
        style={{ left: positions[index].x + '%', top: positions[index].y + '%', outlineColor: color }}
        onClick={() => select(game)} onDoubleClick={() => explore(game)}>
        <Cover game={game} /><span>{index + 1}. {game.name}</span>
      </button>)}
  </div>;
}

function Results({ comparison, token, explore, onUnauthorized }: {
  comparison: Comparison; token: string; explore: (game: GameHit) => void; onUnauthorized: () => void;
}) {
  const { seed, engines } = comparison;
  const network = useRef<HTMLDivElement>(null);
  const [active, setActive] = useState(engines.find(e => e.games.length) ?? engines[0]);
  const [selected, setSelected] = useState<SimilarGame | undefined>(active.games[0]);
  const [pair, setPair] = useState<Relationship>();
  const [branch, setBranch] = useState<Ranking>();
  const [message, setMessage] = useState('');
  const request = useRef(0);
  useEffect(() => () => { request.current++; }, []);

  function select(game: SimilarGame | undefined, engine = active) {
    request.current++;
    setActive(engine);
    setSelected(game);
    setMessage('');
    setPair(undefined);
    setBranch(undefined);
  }

  async function inspect(game: SimilarGame) {
    const id = ++request.current;
    setMessage('상세 정보를 불러오는 중입니다');
    try {
      const [detail, next] = await Promise.all([
        inspectPair(token, seed.appid, game.appid), expandGame(token, game.appid, active.engine),
      ]);
      if (id !== request.current) return;
      setPair(detail);
      setBranch(next);
      setMessage('');
    } catch (error) {
      if (id !== request.current) return;
      if (error instanceof DashboardAuthError) onUnauthorized();
      else setMessage('상세 조회에 실패했습니다. 잠시 후 다시 시도하세요.');
    }
  }

  const games = new Map<number, SimilarGame>();
  for (const engine of engines) {
    for (const game of engine.games) games.set(game.appid, game);
  }
  const ranks = (appid: number) => engines.map(e => e.games.findIndex(g => g.appid === appid));
  const rows = [...games.values()].map(game => {
    const positions = ranks(game.appid);
    return { game, positions, count: positions.filter(p => p >= 0).length };
  }).sort((a, b) => b.count - a.count);

  return <>
    <div className={ui.seed}>
      <h3>{seed.name}</h3>
      <span>AppID {seed.appid} / 리뷰 {num(seed.reviews)}개</span>
    </div>
    <div className={ui.engines} role="group" aria-label="그래프 엔진">
      {engines.map(e => <button type="button" key={e.engine} aria-pressed={active.engine === e.engine}
        style={{ borderBottomColor: colors[e.engine] }} onClick={() => select(e.games[0], e)}>
        <strong>{labels[e.engine]}</strong>
        <span>{e.available ? e.games.length + '개 / ' + e.elapsedMs + 'ms' : '벡터 없음'}</span>
      </button>)}
    </div>
    {selected ? <>
      <div ref={network} className={ui.graphWrap}>
        <Network seed={seed} ranking={active} selected={selected} select={select} explore={explore} />
      </div>
      <div className={ui.detail}>
        <div><h3>{selected.name}</h3>
          <p>{labels[active.engine]} 코사인 유사도 {selected.similarity.toFixed(4)}</p>
        </div>
        <button className={styles.ghost} onClick={() => inspect(selected)}>상세 비교와 2차 탐색</button>
        <button className={styles.ghost} onClick={() => explore(selected)}>이 게임을 중심으로</button>
      </div>
      <div className={ui.tags}>공통 태그 {selected.commonTags.length === 0 ? '없음' :
        selected.commonTags.map(tag => <span key={tag}>{tag}</span>)}</div>
      {message && <p role="status">{message}</p>}
      {pair && branch && <section className={ui.pair}>
        <h3>{pair.target.name} / 리뷰 {num(pair.target.reviews)}개</h3>
        <p>{pair.scores.map(s => labels[s.engine] + ' ' + (s.similarity?.toFixed(4) ?? '—')).join(' / ')}</p>
        <h3>2차 연관 게임</h3>
        <div className={ui.hits}>{branch.games.filter(g => g.appid !== seed.appid).slice(0, 4).map(g =>
          <button key={g.appid} onClick={() => explore(g)}><Cover game={g} />{g.name}</button>)}</div>
        {!branch.games.some(g => g.appid !== seed.appid) && <p>다른 연관 게임이 없습니다.</p>}
      </section>}
    </> : <p className={styles.note}>{active.available ? '조회된 연관 게임이 없습니다.' : '이 게임의 벡터가 없습니다.'}</p>}
    {rows.length > 0 && <>
      <h3>엔진별 상위 10개 비교</h3>
      <p className={styles.note}>두 엔진 이상에서 선택한 게임 {rows.filter(r => r.count > 1).length}개 / 전체 {rows.length}개.
        순위를 누르면 해당 엔진의 연결을 확인할 수 있습니다.</p>
      <div className={ui.rankScroll}>
        <table className={styles.table} aria-label="엔진별 추천 순위">
          <thead><tr><th>게임</th>{engines.map(e => <th key={e.engine}>{labels[e.engine]}</th>)}</tr></thead>
          <tbody>{rows.map(({ game, positions }) => <tr key={game.appid}>
            <td>{game.name}</td>
            {positions.map((rank, i) => <td key={engines[i].engine}>{rank < 0 ? '—' :
              <button onClick={() => {
                select(engines[i].games[rank], engines[i]);
                network.current?.scrollIntoView?.({ block: 'center' });
              }}>
                {rank + 1}위
              </button>}</td>)}
          </tr>)}</tbody>
        </table>
      </div>
    </>}
  </>;
}

export default function GameExplorer({ token, onUnauthorized }: { token: string; onUnauthorized: () => void }) {
  const [query, setQuery] = useState('');
  const [hits, setHits] = useState<GameHit[]>([]);
  const [comparison, setComparison] = useState<Comparison>();
  const [message, setMessage] = useState('');
  const request = useRef(0);
  useEffect(() => () => { request.current++; }, []);

  async function load(game?: GameHit) {
    const id = ++request.current;
    setHits([]);
    setComparison(undefined);
    setMessage('조회 중입니다');
    if (game) setQuery(game.name);
    try {
      if (game) {
        const result = await compareGames(token, game.appid);
        if (id !== request.current) return;
        setComparison(result);
        setMessage('');
      } else {
        const result = await searchGames(token, query.trim());
        if (id !== request.current) return;
        setHits(result);
        setMessage(result.length ? '' : '검색 결과가 없습니다.');
      }
    } catch (error) {
      if (id !== request.current) return;
      if (error instanceof DashboardAuthError) onUnauthorized();
      else setMessage('게임을 불러오지 못했습니다. 잠시 후 다시 시도하세요.');
    }
  }

  return <section className={styles.card}>
    <h2>게임 연관성 탐색</h2>
    <form className={ui.search} onSubmit={event => { event.preventDefault(); if (query.trim()) load(); }}>
      <input aria-label="게임 이름 또는 AppID" placeholder="게임 이름 또는 AppID" value={query} maxLength={255}
        onChange={event => { request.current++; setQuery(event.target.value); setHits([]); setMessage(''); }} />
      <button className={styles.ghost} disabled={!query.trim()}>검색</button>
    </form>
    <p className={styles.note}>현재 리뷰 50개 이상 게임에서 저장된 벡터의 유사도 순으로 비교합니다. 실제 추천에는 인기도와 무작위 선택도 반영됩니다.</p>
    {message && <p role="status">{message}</p>}
    {hits.length > 0 && <div className={ui.hits}>{hits.map(game =>
      <button key={game.appid} onClick={() => load(game)}><Cover game={game} />{game.name} (#{game.appid})</button>)}</div>}
    {comparison && <Results comparison={comparison} token={token} explore={load} onUnauthorized={onUnauthorized} />}
  </section>;
}
