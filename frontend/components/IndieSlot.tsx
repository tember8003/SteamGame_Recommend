"use client";

import GameCard from "./GameCard";
import ReviewPanel, { type ReviewDisplayOptions } from "./ReviewPanel";
import { useT } from "@/lib/i18n/useT";
import type { IndiePick } from "@/lib/types";
import styles from "./IndieSlot.module.css";

const INDIE_REVIEW_OPTIONS: ReviewDisplayOptions = {
  showHeader: false,
  showRatingBar: true,
  showReviewText: false,
};

// 비슷한 게임 추천 아래에 붙는 덜 알려진 인디 칸, picks 가 비면 구분선과 제목까지 모두 숨김
export default function IndieSlot({ picks, rankOffset }: { picks: IndiePick[]; rankOffset: number }) {
  const t = useT();
  if (picks.length === 0) {
    return null;
  }

  return (
    <section className={styles.slot} aria-label={t("similar.indieTitle")}>
      <div className={styles.header}>
        <h3 className={styles.title}>{t("similar.indieTitle")}</h3>
        <p className={styles.note}>{t("similar.indieNote")}</p>
      </div>

      <div className={styles.grid}>
        {picks.map((pick, index) => (
          <div key={`${pick.game.appid}-${index}`} className={styles.item}>
            <GameCard
              discovery
              game={pick.game}
              badge={t("similar.indieReviews", { count: pick.totalReviews })}
              feedback={{ context: "SIMILAR", rank: rankOffset + index }}
            />
            {pick.positiveRating != null ? (
              <ReviewPanel review={{ positiveRating: pick.positiveRating }} options={INDIE_REVIEW_OPTIONS} />
            ) : null}
          </div>
        ))}
      </div>
    </section>
  );
}
