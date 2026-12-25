"use client";
import { useRef, useState } from 'react';
import Link from 'next/link';
import Image from 'next/image';
import { ActionButton } from '@seed-design/react';
import GameCard from '@/components/GameCard';
import { useLocale } from '@/lib/i18n/LocaleProvider';
import { localeHref } from '@/lib/i18n/routing';
import { useT } from '@/lib/i18n/useT';
import { recommendMatch, recommendRandom } from '@/lib/api';
import { currencyFor } from '@/lib/price';
import { mergeShownAppids, toExcludeAppids } from '@/lib/reroll';
import { storefrontGames } from '@/lib/storefront';
import { recordTasteEvent } from '@/lib/taste/api';
import type { MatchExplanation, SteamApp } from '@/lib/types';
import styles from './page.module.css';

type Filters = { sale: boolean; deck: boolean; gem: boolean; budget: string };
export default function Home() {
  const locale = useLocale();
  const ko = locale === 'ko';
  const t = useT();
  const [games, setGames] = useState<SteamApp[]>(storefrontGames);
  const [explanations, setExplanations] = useState<MatchExplanation[]>([]);
  const [tags, setTags] = useState<string[]>([]);
  const [filters, setFilters] = useState<Filters>({ sale: false, deck: false, gem: false, budget: '' });
  const [status, setStatus] = useState<'idle' | 'loading' | 'error' | 'limited'>('idle');
  const [fromApi, setFromApi] = useState(false);
  const [shortfall, setShortfall] = useState(false);
  const requestId = useRef(0);
  const lastReroll = useRef(false);
  // 직전 6개만 빼면 같은 게임이 곧 다시 나오므로 지금까지 본 게임 appid 를 누적해 둔다
  const shownAppids = useRef<number[]>(storefrontGames.map(game => game.appid));
  const loading = status === 'loading';
  async function load(next: Filters, reroll = false) {
    lastReroll.current = reroll;
    const id = ++requestId.current;
    setFilters(next);
    setStatus('loading');
    try {
      const filtered = next.sale || next.deck || next.gem || next.budget !== '';
      const excludeAppids = reroll ? toExcludeAppids(shownAppids.current) : undefined;
      if (filtered) {
        const currency = currencyFor(locale);
        const data = await recommendMatch({ rawText: '', review: 100, currency,
          onSale: next.sale, deckOk: next.deck, hiddenGem: next.gem,
          budgetKrw: currency === 'KRW' && next.budget ? Number(next.budget) : null,
          budgetUsd: currency === 'USD' && next.budget ? Number(next.budget) : null,
          excludeAppids,
        });
        if (requestId.current !== id) return;
        shownAppids.current = mergeShownAppids(reroll ? shownAppids.current : [], data.games);
        setGames(data.games); setExplanations(data.explanations); setTags([]); setShortfall(data.shortfall);
      } else {
        const data = await recommendRandom([], { review: 100, excludeAppids });
        if (requestId.current !== id) return;
        shownAppids.current = mergeShownAppids(reroll ? shownAppids.current : [], data.recommendedGame);
        setGames(data.recommendedGame); setTags(data.usedTags); setExplanations([]); setShortfall(false);
      }
      setFromApi(true); setStatus('idle');
    } catch (error) {
      if (requestId.current !== id) return;
      setStatus(error instanceof Error && /\b429\b/.test(error.message) ? 'limited' : 'error');
    }
  }
  return <main className={styles.main}>
    <div className={styles.intro}>
      <span className={styles.eyebrow}>YOUR NEXT FAVORITE</span>
      <h1>{t('storefront.homeWhatWillYouPlayNext')}</h1>
      <p>{t('storefront.homeStartWithAGameYouLove')}</p>
    </div>
    <div className={styles.filters} aria-label={t('storefront.homeGameFilters')}>
      {([['sale', t('storefront.homeOnSale')], ['deck', t('storefront.homeSteamDeck')], ['gem', t('storefront.homeHiddenGems')]] as const).map(([key, label]) =>
        <button key={key} type="button" aria-pressed={filters[key]} disabled={loading} onClick={() => void load({ ...filters, [key]: !filters[key] })}>{label}</button>)}
      <label className={styles.budget}><span className={styles.srOnly}>{t('storefront.homeMaximumPrice')}</span><select aria-label={t('storefront.homeMaximumPrice')} value={filters.budget} disabled={loading} onChange={event => void load({ ...filters, budget: event.target.value })}>
        <option value="">{t('storefront.homeAnyPrice')}</option>
        {(ko ? [10000, 20000, 30000, 50000] : [10, 20, 30, 50]).map(price => <option key={price} value={price}>{ko ? `${price.toLocaleString('ko-KR')}원 이하` : `Up to $${price}`}</option>)}
      </select></label>
      {(filters.sale || filters.deck || filters.gem || filters.budget) && <button disabled={loading} onClick={() => void load({ sale: false, deck: false, gem: false, budget: '' })}>{t('storefront.homeClear')}</button>}
    </div>
    <div className={styles.sectionHeading}>
      <div><h2>{t('storefront.homeSomethingForYourNextSession')}</h2>{status === 'idle' && <p>{fromApi ? t('storefront.homeGamesFoundWithYourSelectedPreferences') : t('storefront.homeAFewFamiliarFavoritesToGet')}</p>}</div>
      <ActionButton className={styles.refresh} variant="ghost" size="small" disabled={loading} onClick={() => void load(filters, true)}>{t('storefront.homeShuffleGames')} <span aria-hidden="true">↻</span></ActionButton>
    </div>
    {(status === 'error' || status === 'limited') && <div role="alert" className={styles.notice}><p>{status === 'limited' ? (t('storefront.homeTooManyRequestsPleaseTryAgain')) : (t('storefront.homeCouldNotLoadGamesPleaseTry'))}</p><button type="button" onClick={() => void load(filters, lastReroll.current)}>{t('storefront.homeTryAgain')}</button></div>}
    <div aria-live="polite" role="status" className={styles.status}>{loading ? (t('storefront.homeFindingGames')) : ''}</div>
    {status === 'idle' && <>
    {tags.length > 0 && <p className={styles.requestTags}>{t('storefront.homeTagsUsedForThisSelection')}{tags.join(', ')}</p>}
    {shortfall && <p className={styles.notice}>{t('results.shortfall')}</p>}
    <div className={styles.grid} aria-busy={loading}>
      {games.map((game, index) => <GameCard key={`${game.appid}-${index}`} game={game} discovery compact explanation={explanations[index]} />)}
    </div>
    {fromApi && games.length === 0 && <div className={styles.empty}><h3>{t('storefront.homeNoGamesFoundWithTheseFilters')}</h3><p>{t('storefront.homeTryAHigherBudgetOrFewer')}</p></div>}
    </>}
    <section className={styles.tasteInvite}>
      <Image src="/images/taste/ENCS.png" alt="" width="72" height="72" />
      <div><h2>{t('storefront.homeGetToKnowYourPlaystyle')}</h2><p>{t('storefront.homeExploreYourPlaystyleWithPlayerTypes')}</p></div>
      <Link href={localeHref(locale, '/taste/test')} onClick={() => recordTasteEvent('FEATURE_SELECT', 'TASTE')}>{t('storefront.homeTakeTheTasteTest')} →</Link>
    </section>
    <div className={styles.more}>
      <Link href={localeHref(locale, '/library')} onClick={() => recordTasteEvent('FEATURE_SELECT', 'LIBRARY')}>{t('storefront.homeExploreYourSteamLibrary')} ↗</Link>
      <Link href={localeHref(locale, '/taste')}>{t('storefront.homeMeetAllPlayerTypes')} ↗</Link>
    </div>
    <footer className={styles.footer}>{t('storefront.homeAnIndependentProjectNotAffiliatedWith')}</footer>
  </main>;
}
