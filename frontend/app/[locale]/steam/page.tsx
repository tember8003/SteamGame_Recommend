"use client";

import Link from "next/link";
import { useState } from "react";
import ConsoleIcon, { type ConsoleIconName } from "./ConsoleIcon";
import { useLocale } from "@/lib/i18n/LocaleProvider";
import { localeHref } from "@/lib/i18n/routing";
import { useT } from "@/lib/i18n/useT";
import styles from "./page.module.css";
import { recordTasteEvent } from "@/lib/taste/api";
import { REVIEW_GUESS_PATH, REVIEW_GUESS_PUBLIC } from "@/lib/features";

type Feature = { key: ConsoleIconName; href: string };
const GROUPS: { id: string; name: string; cards: Feature[] }[] = [
  { id: "recommendations", name: "hub.recSection", cards: [
    { key: "similar", href: "/steam/similar" },
    { key: "input", href: "/steam/input" },
    { key: "match", href: "/steam/match" },
    { key: "random", href: "/steam/random" },
    { key: "graph", href: "/steam/graph" },
  ] },
  { id: "play-history", name: "hub.profileSection", cards: [
    { key: "library", href: "/library" },
    { key: "profile", href: "/steam/profile" },
    { key: "recent", href: "/steam/recent" },
  ] },
  { id: "minigames", name: "hub.gameSection", cards: [
    { key: "choice", href: "/steam/choice" },
    ...(REVIEW_GUESS_PUBLIC ? [{ key: "reviewGuess", href: REVIEW_GUESS_PATH } satisfies Feature] : []),
  ] },
];

export default function SteamHubPage() {
  const t = useT();
  const locale = useLocale();
  const [filter, setFilter] = useState("all");
  const [preview, setPreview] = useState(GROUPS[0].cards[0]);
  const groups = GROUPS.filter(group => filter === "all" || filter === group.id);
  const filters = [
    { id: "all", label: t("hub.all") },
    ...GROUPS.map(group => ({ id: group.id, label: t(group.name) })),
  ];

  return (
    <main className={styles.main}>
      <div className={styles.console}>
        <div className={styles.rail} aria-hidden="true"><b>PLAYALIKE</b><i /></div>
        <div className={styles.screen}>
          <header className={styles.intro}>
            <h1><ConsoleIcon name="profile" />{t("hub.title")}</h1>
            <span className={styles.count} role="status" aria-atomic="true">
              {filter === "all" ? t("hub.all") : t(groups[0].name)}{" "}
              <b>{groups.reduce((count, group) => count + group.cards.length, 0)}</b>
            </span>
          </header>
          <div className={styles.filters} role="group" aria-label={t("hub.title")}>
            {filters.map(item => (
              <button key={item.id} type="button" aria-pressed={item.id === filter}
                onClick={() => {
                  setFilter(item.id);
                  setPreview((GROUPS.find(group => group.id === item.id) ?? GROUPS[0]).cards[0]);
                }}>{item.label}</button>
            ))}
          </div>
          <div className={styles.grid}>
            {groups.map(group => (
              <section className={styles.section} aria-label={t(group.name)} key={group.id}>
                {group.cards.map(card => (
                  <Link key={card.key} href={localeHref(locale, card.href)}
                    aria-description={t(`hub.cards.${card.key}.desc`)} className={styles.tile} data-selected={card.key === preview.key}
                    onPointerEnter={() => setPreview(card)} onFocus={() => setPreview(card)}
                    onClick={card.href === "/library" ? () => recordTasteEvent("FEATURE_SELECT", "LIBRARY") : undefined}>
                    <ConsoleIcon name={card.key} />
                    <span>{t(`hub.cards.${card.key}.title`)}</span>
                  </Link>
                ))}
              </section>
            ))}
          </div>
          <div className={styles.preview}>
            <ConsoleIcon name={preview.key} />
            <div><strong>{t(`hub.cards.${preview.key}.title`)}</strong>
              <p>{t(`hub.cards.${preview.key}.desc`)}</p></div>
          </div>
        </div>
        <div className={styles.bottom} aria-hidden="true"><i /><span>PLAYALIKE</span><b /></div>
      </div>
    </main>
  );
}
