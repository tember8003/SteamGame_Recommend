import styles from './station-emblem.module.css';

export default function CollectionChest() {
  // 실제 게임 수는 UI가 표시하므로 원화에는 숫자를 넣지 않는다.
  // eslint-disable-next-line @next/next/no-img-element
  return <img className={styles.emblem} src="/images/library/items/collection-chest.webp" width={384} height={384} alt="" aria-hidden="true" loading="lazy" decoding="async" />;
}
