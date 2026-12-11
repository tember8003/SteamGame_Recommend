import styles from './station-emblem.module.css';

export type StationKind = 'warehouse' | 'gallery' | 'attributes' | 'map';

export default function StationEmblem({ kind }: { kind: StationKind }) {
  // 작은 표시 크기에 맞춰 여백과 해상도를 정리한 로컬 원화를 사용한다.
  // eslint-disable-next-line @next/next/no-img-element
  return <img className={styles.emblem} data-library-icon src={`/images/library/items/icon-${kind}.webp`} width={128} height={128} alt="" aria-hidden="true" loading="lazy" decoding="async" />;
}
