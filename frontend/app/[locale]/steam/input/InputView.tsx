"use client";

import { useEffect, useRef, useState } from "react";
import WorkshopIntro from "@/components/WorkshopIntro";
import GlassPanel from "@/components/ui/GlassPanel";
import RecommendResults, { type ReviewDisplayOptions } from "@/components/RecommendResults";
import { useT } from "@/lib/i18n/useT";
import { recommendInput } from "@/lib/api";
import { mergeShownAppids, toExcludeAppids } from "@/lib/reroll";
import { scrollToResultsIfBelow } from "@/lib/scrollToResults";
import type { RecommendationResult } from "@/lib/types";
import styles from "./page.module.css";

// input.html 의 리뷰 섹션 구성(제목 있음, 추천율 막대 있음, 원문 없음)
const REVIEW_OPTIONS: ReviewDisplayOptions = {
  showHeader: true,
  showRatingBar: true,
  showReviewText: false,
};

const MIN_TEXT_LENGTH = 3;

type Status = "idle" | "loading" | "error" | "rateLimited";

// 429 응답은 lib/api.ts 가 `POST ... failed: 429` 형태의 메시지로 던지므로 여기서 상태코드만 골라냄
function isRateLimitError(error: unknown): boolean {
  return error instanceof Error && /\b429\b/.test(error.message);
}

// 원본 input.html(텍스트로 게임 취향을 설명하면 추천을 받는 화면)을 /steam/input 라우트로 옮김
export default function InputView({ initialQuery }: { initialQuery: string }) {
  const t = useT();
  // 서버가 읽어 준 ?q= 를 입력창 초기값으로만 씀, 자동 제출은 하지 않고 사용자가 버튼을 눌러야 추천이 돎
  const [text, setText] = useState(initialQuery);
  const [review, setReview] = useState(1000);
  const [koreanOnly, setKoreanOnly] = useState(false);
  const [freeOnly, setFreeOnly] = useState(false);

  const [result, setResult] = useState<RecommendationResult | null>(null);
  const [shownAppids, setShownAppids] = useState<number[]>([]);
  const [status, setStatus] = useState<Status>("idle");
  const [invalid, setInvalid] = useState(false);

  const textRef = useRef<HTMLTextAreaElement>(null);
  const resultPanelRef = useRef<HTMLElement>(null);

  // 쌓인 배치에서는 추천 결과가 입력 패널 아래에 나타나므로, 결과가 도착하면 결과 패널 머리로 이동함
  useEffect(() => {
    if (!result) return;
    scrollToResultsIfBelow(resultPanelRef.current);
  }, [result]);

  // isFresh 가 true 면 새 검색(이전에 나온 게임을 제외하지 않음), false 면 다시추천(누적된 appid 를 제외함)
  async function runRecommend(isFresh: boolean) {
    const trimmed = text.trim();
    if (trimmed.length < MIN_TEXT_LENGTH) {
      setInvalid(true);
      textRef.current?.focus();
      setTimeout(() => setInvalid(false), 2000);
      return;
    }

    setStatus("loading");
    try {
      const data = await recommendInput(trimmed, {
        review,
        koreanCheck: koreanOnly,
        freeCheck: freeOnly,
        excludeAppids: isFresh ? undefined : toExcludeAppids(shownAppids),
      });
      setResult(data);
      setShownAppids((prev) => mergeShownAppids(isFresh ? [] : prev, data.recommendedGame));
      setStatus("idle");
    } catch (error) {
      setResult(null);
      setStatus(isRateLimitError(error) ? "rateLimited" : "error");
    }
  }

  function handleSubmit() {
    void runRecommend(true);
  }

  function handleRecommendAgain() {
    void runRecommend(false);
  }

  function handleKeyDown(e: React.KeyboardEvent<HTMLTextAreaElement>) {
    if (e.key === "Enter" && e.ctrlKey) {
      e.preventDefault();
      handleSubmit();
    }
  }

  const loading = status === "loading";
  const games = result?.recommendedGame ?? [];

  return (
    <div className={styles.page}>


      <main className={styles.main}>
        <WorkshopIntro place="explorer" title={t("input.title")} subtitle={t("input.subtitle")} />

        <div className={styles.layout}>
          <GlassPanel as="aside" className={styles.panel}>
            <h2 className={styles.panelTitle}>{t("input.panelTitle")}</h2>

            <div className={styles.warning}>{t("input.warning")}</div>

            <div className={styles.field}>
              <label className={styles.label} htmlFor="input-text">
                {t("input.featuresLabel")}
              </label>
              <textarea
                id="input-text"
                ref={textRef}
                className={`${styles.textarea} ${invalid ? styles.invalid : ""}`}
                placeholder={t("input.placeholder")}
                value={text}
                onChange={(e) => setText(e.target.value)}
                onKeyDown={handleKeyDown}
              />
            </div>

            <div className={styles.controls}>
              <h3 className={styles.controlsTitle}>{t("common.options")}</h3>
              <div className={styles.controlItem}>
                <label htmlFor="input-review">{t("common.reviewCount")}</label>
                <input
                  type="number"
                  id="input-review"
                  min={0}
                  max={100000}
                  value={review}
                  onChange={(e) => setReview(Number(e.target.value))}
                />
              </div>
              <div className={styles.controlItem}>
                <label htmlFor="input-korean">{t("common.koreanSupportOnly")}</label>
                <input
                  type="checkbox"
                  id="input-korean"
                  checked={koreanOnly}
                  onChange={(e) => setKoreanOnly(e.target.checked)}
                />
              </div>
              <div className={styles.controlItem}>
                <label htmlFor="input-free">{t("common.freeGamesOnly")}</label>
                <input
                  type="checkbox"
                  id="input-free"
                  checked={freeOnly}
                  onChange={(e) => setFreeOnly(e.target.checked)}
                />
              </div>
            </div>

            <button type="button" className={styles.submitBtn} onClick={handleSubmit} disabled={loading}>
              {loading ? <span className={styles.spinner} aria-hidden="true" /> : null}
              {t("common.getRecommendations")}
            </button>
          </GlassPanel>

          <GlassPanel as="section" ref={resultPanelRef} className={styles.resultPanel}>
            <div className={styles.resultHeader}>
              <h2 className={styles.resultTitle}>{t("input.resultTitle")}</h2>
              <p className={styles.resultSubtitle}>{t("input.resultSubtitle")}</p>
            </div>

            {status === "error" ? (
              <div className={styles.notice}>
                <h3>{t("common.errorTitle")}</h3>
                <p>{t("common.tryAgainLater")}</p>
              </div>
            ) : status === "rateLimited" ? (
              <div className={styles.notice}>
                <h3>{t("common.rateTitle")}</h3>
                <p>{t("common.rateHint")}</p>
              </div>
            ) : result && games.length === 0 ? (
              <div className={styles.notice}>
                <h3>{t("common.noGames")}</h3>
                <p>{t("input.noGamesHint")}</p>
              </div>
            ) : result && games.length > 0 ? (
              <RecommendResults
                usedTags={result.usedTags}
                games={games}
                reviews={result.review}
                context="INPUT"
                reviewOptions={REVIEW_OPTIONS}
                onRecommendAgain={handleRecommendAgain}
                recommendAgainDisabled={loading}
              />
            ) : (
              <div className={styles.notice}>
                <h3>{t("input.ready")}</h3>
                <p>{t("input.readyHint1")}</p>
                <p>{t("input.readyHint2")}</p>
              </div>
            )}
          </GlassPanel>
        </div>
      </main>
    </div>
  );
}
