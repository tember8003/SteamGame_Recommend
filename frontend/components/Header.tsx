"use client";
import { useT } from '@/lib/i18n/useT';
import { useRef, useState } from 'react';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { Dialog, Portal } from '@seed-design/react';
import LanguageToggle from './LanguageToggle';
import Sidebar, { NavIcon } from './Sidebar';
import { useLocale } from '@/lib/i18n/LocaleProvider';
import { localeHref } from '@/lib/i18n/routing';
import styles from './Header.module.css';

export default function Header() {
  const locale = useLocale();
  const t = useT();
  const router = useRouter();
  const input = useRef<HTMLInputElement>(null);
  const [open, setOpen] = useState(false);
  return <header className={styles.header}>
    <div className={styles.brandGroup}>
      <Dialog.Root open={open} onOpenChange={setOpen}>
        <Dialog.Trigger className={styles.menu} aria-label={t('storefront.headerOpenMenu')}>☰</Dialog.Trigger>
        <Portal><Dialog.Backdrop className={styles.backdrop} /><Dialog.Positioner className={styles.positioner}>
          <Dialog.Content className={styles.drawer}>
            <div className={styles.drawerHeading}><Dialog.Title>{t('storefront.headerExplorePlayalike')}</Dialog.Title><Dialog.CloseButton aria-label={t('storefront.headerCloseMenu')}>×</Dialog.CloseButton></div>
            <Dialog.Description className={styles.srOnly}>{t('storefront.headerDiscoverGamesYourPlaystyleAndMini')}</Dialog.Description>
            <Sidebar onNavigate={() => setOpen(false)} />
          </Dialog.Content>
        </Dialog.Positioner></Portal>
      </Dialog.Root>
      <Link href={localeHref(locale, '/')} className={styles.brand} aria-label="Playalike home">
        <svg width="28" height="25" viewBox="0 0 32 28" fill="none" stroke="currentColor" strokeWidth="2" aria-hidden="true"><rect x="2" y="2" width="28" height="18" rx="2"/><path d="M10 25h12 M16 20v5 M7 7h18" /></svg><span>PLAYALIKE</span>
      </Link>
    </div>
    <form className={styles.search} onSubmit={event => { event.preventDefault(); const q = input.current?.value.trim(); if (q) router.push(localeHref(locale, '/steam/match') + '?q=' + encodeURIComponent(q)); }}>
      <NavIcon name="search" /><input ref={input} name="q" maxLength={500} aria-label={t('storefront.headerSearchAGameOrDescribeYour')} placeholder={t('storefront.headerAGameYouLoveOrA')} required />
      <button type="submit" aria-label={t('storefront.headerSearch')}>↵</button>
    </form>
    <LanguageToggle />
  </header>;
}
