"use client";

import GameCard from "./GameCard";
import ReviewPanel, { type ReviewDisplayOptions } from "./ReviewPanel";
import { useT } from "@/lib/i18n/useT";
import type { MatchExplanation, ReviewResponse, SteamApp } from "@/lib/types";
import styles from "./MatchResults.module.css";

// /match 결과 영역, usedTags 가 없고 게임마다 설명이 붙는 점이 RecommendResults 와 다름
export default function MatchResults({
  games,
  reviews,
  explanations,
  shortfall,
  reviewOptions,
  onRecommendAgain,
  recommendAgainDisabled,
}: {
  games: SteamApp[];
  reviews: ReviewResponse[];
  explanations: MatchExplanation[];
  shortfall: boolean;
  reviewOptions: ReviewDisplayOptions;
  onRecommendAgain: () => void;
  recommendAgainDisabled?: boolean;
}) {
  const t = useT();
  return (
    <div className={styles.results}>
      {/* 홈 화면의 '다른 게임 보기' 위치와 맞춰 결과 헤더 오른쪽에도 다시 추천 버튼을 둔다 */}
      <div className={styles.resultsHeader}>
        {shortfall ? (
          <p className={styles.shortfall}>{t("results.shortfall")}</p>
        ) : null}
        <button
          type="button"
          className={styles.topRecommendAgainBtn}
          onClick={onRecommendAgain}
          disabled={recommendAgainDisabled}
        >
          {t("common.recommendAgain")} <span aria-hidden="true">↻</span>
        </button>
      </div>

      <div className={styles.grid}>
        {games.map((game, index) => (
          <div key={`${game.appid}-${index}`} className={styles.resultItem}>
            <GameCard discovery
              game={game}
              feedback={{ context: "MATCH", rank: index }}
              explanation={explanations[index]}
            />
            <ReviewPanel review={reviews[index]} options={reviewOptions} />
          </div>
        ))}
      </div>

      <div className={styles.recommendAgainRow}>
        <button
          type="button"
          className={styles.recommendAgainBtn}
          onClick={onRecommendAgain}
          disabled={recommendAgainDisabled}
        >
          {t("common.recommendAgain")}
        </button>
      </div>
    </div>
  );
}
