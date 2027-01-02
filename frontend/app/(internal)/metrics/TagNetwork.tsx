import { useEffect, useEffectEvent, useRef, useState } from 'react';
import type { Core } from 'cytoscape';
import type { TagPair } from './types';
import { num } from './format';
import styles from './dashboard.module.css';

function Graph({ pairs, selected, onSelect }: {
  pairs: TagPair[]; selected: string; onSelect: (tag: string) => void;
}) {
  const container = useRef<HTMLDivElement>(null);
  const instance = useRef<Core | null>(null);
  const currentTag = useEffectEvent(() => selected);
  const [detail, setDetail] = useState('');
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    const el = container.current;
    if (!el?.clientWidth) return;
    let disposed = false;
    let observer: ResizeObserver | undefined;
    Promise.all([import('cytoscape'), document.fonts.ready]).then(([{ default: cytoscape }]) => {
      if (disposed) return;
      const counts = new Map<string, number>();
      const edges = pairs.map(({ tag1, tag2, games1, games2, sharedGames }, i) => {
        counts.set(tag1, games1);
        counts.set(tag2, games2);
        return { data: { id: 'edge-' + i, source: 'tag-' + tag1, target: 'tag-' + tag2,
          sharedGames, weight: 1 + 5 * sharedGames / pairs[0].sharedGames } };
      });
      const max = Math.max(...counts.values());
      const nodes = [...counts].map(([tag, count]) => ({
        data: { id: 'tag-' + tag, tag, size: 10 + 25 * Math.sqrt(count / max) },
      }));
      const cy = cytoscape({
        container: el, elements: [...nodes, ...edges], userZoomingEnabled: false,
        userPanningEnabled: false, autoungrabify: true, boxSelectionEnabled: false,
        layout: { name: 'preset', fit: false },
        style: [
          { selector: 'node', style: {
            label: 'data(tag)', width: 'data(size)', height: 'data(size)', 'background-color': '#6284a9',
            'font-family': 'NEXON Lv1 Gothic', 'font-size': 12, color: '#eee',
            'text-valign': 'bottom', 'text-margin-y': 4, 'text-outline-color': '#1a1a19', 'text-outline-width': 2,
          } },
          { selector: 'edge', style: { width: 'data(weight)', 'line-color': '#343433', 'curve-style': 'bezier' } },
          { selector: 'edge.active', style: { 'line-color': '#3987e5', opacity: 0.8, 'z-index': 2 } },
          { selector: 'node.active', style: { 'background-color': '#e57d42' } },
        ],
      });
      instance.current = cy;
      function layout() {
        cy.resize();
        cy.viewport({ zoom: 1, pan: { x: 0, y: 0 } });
        const center = cy.nodes('.active').first();
        const others = cy.nodes().not(center).sort((a, b) => b.data('size') - a.data('size'));
        const x = cy.width() / 2;
        const y = cy.height() / 2 - 8;
        center.position({ x, y });
        const inner = others.length > 10 ? Math.floor(others.length / 3) : 0;
        others.forEach((node, i) => {
          const count = i < inner ? inner : others.length - inner;
          const angle = 2 * Math.PI * (i < inner ? i : i - inner) / count - Math.PI / 2;
          const radius = i < inner ? 0.5 : 1;
          node.position({
            x: x + Math.cos(angle) * (x - 50) * radius,
            y: y + Math.sin(angle) * (y - 30) * radius,
          });
        });
      }
      const highlight = (tag: string) => {
        cy.elements().removeClass('active');
        const node = cy.getElementById('tag-' + tag);
        node.addClass('active');
        node.connectedEdges().addClass('active');
        setDetail('');
        layout();
      };
      cy.on('highlight', e => highlight(e.target.data('tag')));
      highlight(currentTag());
      observer = new ResizeObserver(layout);
      observer.observe(el);
      cy.on('tap', 'node', e => onSelect(e.target.data('tag')));
      cy.on('tap', 'edge', e => {
        const edge = e.target;
        setDetail(edge.source().data('tag') + ' + ' + edge.target().data('tag') +
          ' / 공동 게임 ' + num(edge.data('sharedGames')) + '개');
      });
    }).catch(() => { if (!disposed) setFailed(true); });
    return () => {
      disposed = true;
      observer?.disconnect();
      instance.current?.destroy();
      instance.current = null;
    };
  }, [pairs, onSelect]);

  useEffect(() => {
    instance.current?.getElementById('tag-' + selected).emit('highlight');
  }, [selected]);
  return failed ? <p>그래프를 불러오지 못했습니다</p> :
    <div>
      <div ref={container} className={styles.network} aria-hidden="true" />
      <p className={styles.graphDetail} aria-live="polite">{detail || '태그를 누르면 연결이 강조되고, 선을 누르면 공동 게임 수가 표시됩니다.'}</p>
    </div>;
}

export default function TagNetwork({ pairs }: { pairs: TagPair[] }) {
  const [tag, setTag] = useState(pairs[0]?.tag1);
  const counts = new Map<string, number>();
  const neighbors = [];
  for (const pair of pairs) {
    counts.set(pair.tag1, pair.games1);
    counts.set(pair.tag2, pair.games2);
    if (pair.tag1 === tag || pair.tag2 === tag) {
      neighbors.push({ tag: pair.tag1 === tag ? pair.tag2 : pair.tag1, shared: pair.sharedGames });
    }
  }
  return <section className={styles.card}>
    <h2>태그 동시 등장</h2>
    {!pairs.length ? <p>태그 쌍 기록이 없습니다</p> : <>
      <p className={styles.note}>현재 리뷰 50개 이상 게임 기준입니다. 원 크기는 게임 수, 선 두께는 두 태그가 함께 붙은 게임 수입니다.</p>
      <div className={styles.networkGrid}>
        <Graph pairs={pairs} selected={tag} onSelect={setTag} />
        <div>
          <label>기준 태그
            <select value={tag} onChange={e => setTag(e.target.value)}>
              {[...counts.keys()].sort().map(name => <option key={name}>{name}</option>)}
            </select>
          </label>
          <p className={styles.note}>{tag} 게임 {num(counts.get(tag) ?? 0)}개 중</p>
          <ul className={styles.neighbors} aria-label="연결 태그">
            {neighbors.map(n => <li key={n.tag}>
              <button onClick={() => setTag(n.tag)}><span>{n.tag}</span><b>{num(n.shared)}개</b></button>
            </li>)}
          </ul>
        </div>
      </div>
    </>}
  </section>;
}
