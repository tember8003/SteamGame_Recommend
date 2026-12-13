"use client";

import { useId, useSyncExternalStore, type CSSProperties } from 'react';
import styles from './LibraryAmbience.module.css';

type Screen = { x: number; y: number; width: number; height: number };
type Light = { x: number; y: number; rx: number; ry: number; fire?: boolean };
type Ambience = { screen?: Screen; lights: Light[] };

// 원화 좌표를 사용해 화면 비율이 달라져도 광원이 실제 물체를 따라가게 한다.
const places: Record<string, Ambience> = {
  default: { screen: { x: 674, y: 355, width: 51, height: 48 }, lights: [{ x: 560, y: 374, rx: 100, ry: 90 }] },
  action: { screen: { x: 814, y: 366, width: 43, height: 37 }, lights: [{ x: 564, y: 371, rx: 106, ry: 90 }] },
  racing: { screen: { x: 1187, y: 415, width: 33, height: 32 }, lights: [{ x: 640, y: 250, rx: 145, ry: 120 }] },
  rpg: { lights: [{ x: 396, y: 426, rx: 95, ry: 92 }, { x: 946, y: 566, rx: 152, ry: 96, fire: true }] },
  strategy: { lights: [{ x: 776, y: 386, rx: 112, ry: 96 }] },
  survival: { lights: [{ x: 660, y: 205, rx: 138, ry: 120 }] },
  farming: { lights: [{ x: 744, y: 406, rx: 106, ry: 100 }] },
  horror: { lights: [{ x: 570, y: 382, rx: 98, ry: 88 }] },
  puzzle: { lights: [{ x: 540, y: 340, rx: 108, ry: 96 }] },
  story: { lights: [{ x: 570, y: 420, rx: 100, ry: 88 }, { x: 254, y: 574, rx: 75, ry: 80 }] },
};

function subscribeVisibility(callback: () => void) {
  document.addEventListener('visibilitychange', callback);
  return () => document.removeEventListener('visibilitychange', callback);
}

const visible = () => !document.hidden;
const serverVisible = () => false;

export default function LibraryAmbience({ place }: { place: string }) {
  const id = useId();
  const running = useSyncExternalStore(subscribeVisibility, visible, serverVisible);
  const { screen, lights } = places[place] ?? places.default;
  const lampId = `${id}-lamp`, screenId = `${id}-screen`, bandId = `${id}-band`;

  return <svg className={styles.ambience} data-library-ambience data-motion={running ? 'running' : 'paused'} viewBox="0 0 1280 720" preserveAspectRatio="xMidYMid slice" aria-hidden="true" focusable="false">
    <defs>
      <radialGradient id={lampId}>
        <stop offset="0" stopColor="#ffd39b" stopOpacity=".8" />
        <stop offset=".45" stopColor="#edb875" stopOpacity=".3" />
        <stop offset="1" stopColor="#edb875" stopOpacity="0" />
      </radialGradient>
      {screen ? <>
        <clipPath id={screenId}><rect {...screen} rx={5} /></clipPath>
        <linearGradient id={bandId} x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stopColor="#e4f1d7" stopOpacity="0" />
          <stop offset=".5" stopColor="#e4f1d7" stopOpacity="1" />
          <stop offset="1" stopColor="#e4f1d7" stopOpacity="0" />
        </linearGradient>
      </> : null}
    </defs>
    {lights.map((light, index) => <ellipse key={index} cx={light.x} cy={light.y} rx={light.rx} ry={light.ry} fill={`url(#${lampId})`} className={`${styles.lampGlow} ${light.fire ? styles.fireGlow : ''}`} style={{ animationDelay: `${-index * 3.6}s` }} />)}
    {screen ? <g clipPath={`url(#${screenId})`} data-ambient-crt>
      <rect {...screen} className={styles.screenLight} fill="#c8dfc9" />
      <rect x={screen.x} y={screen.y - 8} width={screen.width} height={8} className={styles.refreshBand} fill={`url(#${bandId})`} style={{ '--screen-travel': `${screen.height + 8}px` } as CSSProperties} />
    </g> : null}
  </svg>;
}
