"use client";

import GameCard from "./GameCard";
import ReviewPanel, { type ReviewDisplayOptions } from "./ReviewPanel";
import { useT } from "@/lib/i18n/useT";
import type { FeedbackContext, ReviewResponse, SteamApp } from "@/lib/types";
import styles from "./RecommendResults.module.css";

// ReviewDisplayOptions 는 ReviewPanel 로 옮겼지만, 기존 페이지들이 이 모듈에서 import 하므로 재export 함
export type { ReviewDisplayOptions } from "./ReviewPanel";

// 세 추천 페이지(input, random, similar)가 공통으로 쓰는 결과 영역
// usedTags 칩, GameCard + 리뷰 패널 목록, 다시추천 버튼을 한 번에 그림
export default function RecommendResults({
  usedTags,
  usedTagsLabel,
  games,
  reviews,
  context,
  steamId,
  reviewOptions,
  onRecommendAgain,
  recommendAgainDisabled,
  recommendAgainLabel,
}: {
  usedTags: string[];
  usedTagsLabel?: string;
  games: SteamApp[];
  reviews: ReviewResponse[];
  context: FeedbackContext;
  steamId?: string | null;
  reviewOptions: ReviewDisplayOptions;
  onRecommendAgain: () => void;
  recommendAgainDisabled?: boolean;
  recommendAgainLabel?: string;
}) {
  const t = useT();
  // 라벨을 안 넘기면 공통 문구로 떨어짐, 화면별로 다른 라벨은 호출부가 t 로 넘김
  const tagsLabel = usedTagsLabel ?? t("common.usedTags");
  const againLabel = recommendAgainLabel ?? t("common.recommendAgain");
  const topAgainButton = (
    <button
      type="button"
      className={styles.topRecommendAgainBtn}
      onClick={onRecommendAgain}
      disabled={recommendAgainDisabled}
    >
      {againLabel} <span aria-hidden="true">↻</span>
    </button>
  );

  return (
    <div className={styles.results}>
      {usedTags.length > 0 ? (
        <div className={styles.usedTags}>
          {/* 홈 화면의 '다른 게임 보기' 위치와 맞춰 결과 헤더 오른쪽에도 다시 추천 버튼을 둔다 */}
          <div className={styles.resultsHeader}>
            <h4>{tagsLabel}</h4>
            {topAgainButton}
          </div>
          <div className={styles.tagList}>
            {usedTags.map((tag) => (
              <span key={tag} className={styles.tag}>
                {tag}
              </span>
            ))}
          </div>
        </div>
      ) : (
        <div className={styles.resultsHeaderEnd}>{topAgainButton}</div>
      )}

      <div className={styles.grid}>
        {games.map((game, index) => (
          <div key={`${game.appid}-${index}`} className={styles.resultItem}>
            <GameCard discovery game={game} feedback={{ context, rank: index, steamId }} />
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
          {againLabel}
        </button>
      </div>
    </div>
  );
}
