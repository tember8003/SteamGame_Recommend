"use client";

import Link from "next/link";
import GlassPanel from "@/components/ui/GlassPanel";
import { useLocale } from "@/lib/i18n/LocaleProvider";
import { localeHref } from "@/lib/i18n/routing";
import { useT } from "@/lib/i18n/useT";
import styles from "./page.module.css";
import { recordTasteEvent } from "@/lib/taste/api";
import { REVIEW_GUESS_PATH, REVIEW_GUESS_PUBLIC } from "@/lib/features";

type Feature = { key: string; href: string; cta: "start" | "play" };
const GROUPS: { id: string; name: string; cards: Feature[] }[] = [
  { id: "recommendations", name: "hub.recSection", cards: [
    { key: "similar", href: "/steam/similar", cta: "start" },
    { key: "input", href: "/steam/input", cta: "start" },
    { key: "match", href: "/steam/match", cta: "start" },
    { key: "random", href: "/steam/random", cta: "start" },
    { key: "graph", href: "/steam/graph", cta: "start" },
  ] },
  { id: "play-history", name: "hub.profileSection", cards: [
    { key: "library", href: "/library", cta: "start" },
    { key: "profile", href: "/steam/profile", cta: "start" },
    { key: "recent", href: "/steam/recent", cta: "start" },
  ] },
  { id: "minigames", name: "hub.gameSection", cards: [
    { key: "choice", href: "/steam/choice", cta: "play" },
    ...(REVIEW_GUESS_PUBLIC ? [{ key: "reviewGuess", href: REVIEW_GUESS_PATH, cta: "play" as const }] : []),
  ] },
];

export default function SteamHubPage() {
  const t = useT();
  const locale = useLocale();
  return (
    <div className={styles.page}>

      <main className={styles.main}>
        <header className={styles.intro}>
          <h1>{t("hub.title")}</h1>
          <p>{t("hub.subtitle")}</p>
        </header>
        {GROUPS.map((group) => (
          <section className={styles.section} key={group.id} aria-labelledby={`feature-${group.id}`}>
            <h2 className={styles.sectionTitle} id={`feature-${group.id}`}>{t(group.name)}</h2>
            <div className={styles.grid}>
              {group.cards.map((card) => (
                <GlassPanel as="article" className={styles.card} key={card.href}>
                  <Link href={localeHref(locale, card.href)} className={styles.cardLink} onClick={card.href === "/library" ? () => recordTasteEvent('FEATURE_SELECT', 'LIBRARY') : undefined}>
                    <h3 className={styles.cardTitle}>{t(`hub.cards.${card.key}.title`)}</h3>
                    <p className={styles.cardDesc}>{t(`hub.cards.${card.key}.desc`)}</p>
                    <span className={styles.cta}>{t(`hub.cta.${card.cta}`)} <span aria-hidden="true">›</span></span>
                  </Link>
                </GlassPanel>
              ))}
            </div>
          </section>
        ))}
      </main>
    </div>
  );
}
