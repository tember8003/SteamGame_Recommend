"use client";
import type { ReactNode } from 'react';
import Header from './Header';
import Sidebar from './Sidebar';
import styles from './SiteShell.module.css';
import { useLocale } from '@/lib/i18n/LocaleProvider';
export default function SiteShell({ children }: { children: ReactNode }) {
  const ko = useLocale() === 'ko';
  return <div className={styles.shell}>
    <a href="#page-content" className={styles.skip}>{ko ? '본문으로 건너뛰기' : 'Skip to content'}</a>
    <Header />
    <div className={styles.body}>
      <aside className={styles.sidebar}><Sidebar /></aside>
      <div id="page-content" tabIndex={-1} className={styles.content}>{children}</div>
    </div>
  </div>;
}
