"use client";

import { useEffect, useMemo, useRef, useState } from "react";
import WorkshopIntro from "@/components/WorkshopIntro";
import GlassPanel from "@/components/ui/GlassPanel";
import RecommendResults, { type ReviewDisplayOptions } from "@/components/RecommendResults";
import MinReviewControl from "@/components/MinReviewControl";
import { useT } from "@/lib/i18n/useT";
import { recommendRandom } from "@/lib/api";
import { mergeShownAppids, toExcludeAppids } from "@/lib/reroll";
import { RANDOM_TAGS } from "@/lib/randomTags";
import { scrollToResultsIfBelow } from "@/lib/scrollToResults";
import type { RecommendationResult } from "@/lib/types";
import styles from "./page.module.css";


// random.html 의 리뷰 섹션 구성(제목 없음, 추천율 막대 없음, 원문 있음)
const REVIEW_OPTIONS: ReviewDisplayOptions = {
  showHeader: false,
  showRatingBar: false,
  showReviewText: true,
};

type Status = "idle" | "loading" | "error" | "rateLimited";
type TagTab = "include" | "exclude";

function isRateLimitError(error: unknown): boolean {
  return error instanceof Error && /\b429\b/.test(error.message);
}

function isNoMatchError(error: unknown): boolean {
  return error instanceof Error && /\b404\b/.test(error.message);
}

// 원본 random.html(태그를 고르면 그 태그들로 게임을 추천받는 화면)을 /steam/random 라우트로 옮김
export default function RandomRecommendPage() {
  const t = useT();
  const [activeTab, setActiveTab] = useState<TagTab>("include");
  const [searchTerm, setSearchTerm] = useState("");
  const [selectedTags, setSelectedTags] = useState<string[]>([]);
  const [excludedTags, setExcludedTags] = useState<string[]>([]);

  const [review, setReview] = useState(1000);
  const [koreanOnly, setKoreanOnly] = useState(false);
  const [freeOnly, setFreeOnly] = useState(false);

  const [result, setResult] = useState<RecommendationResult | null>(null);
  const [shownAppids, setShownAppids] = useState<number[]>([]);
  const [status, setStatus] = useState<Status>("idle");
  const resultPanelRef = useRef<HTMLElement>(null);

  // 결과 패널이 화면 아래에 있거나 하단 다시 추천으로 머리가 위로 올라갔을 때 결과 머리로 이동한다
  useEffect(() => {
    if (!result) return;
    scrollToResultsIfBelow(resultPanelRef.current);
  }, [result]);

  const filteredTags = useMemo(() => {
    const term = searchTerm.trim().toLowerCase();
    if (!term) return RANDOM_TAGS;
    return RANDOM_TAGS.filter((tag) => tag.toLowerCase().includes(term));
  }, [searchTerm]);

  // 한쪽 탭에서 태그를 고르면 반대쪽 목록에서는 자동으로 빼서 포함과 제외 충돌을 막는다
  function toggleTag(tag: string) {
    if (activeTab === "include") {
      if (selectedTags.includes(tag)) {
        setSelectedTags((prev) => prev.filter((item) => item !== tag));
      } else {
        setSelectedTags((prev) => [...prev, tag]);
        setExcludedTags((prev) => prev.filter((item) => item !== tag));
      }
      return;
    }

    if (excludedTags.includes(tag)) {
      setExcludedTags((prev) => prev.filter((item) => item !== tag));
    } else {
      setExcludedTags((prev) => [...prev, tag]);
      setSelectedTags((prev) => prev.filter((item) => item !== tag));
    }
  }

  async function runRecommend(isFresh: boolean) {
    setStatus("loading");
    try {
      const data = await recommendRandom(selectedTags, {
        review,
        koreanCheck: koreanOnly,
        freeCheck: freeOnly,
        excludedTag: excludedTags.length > 0 ? excludedTags : null,
        excludeAppids: isFresh ? undefined : toExcludeAppids(shownAppids),
      });
      setResult(data);
      setShownAppids((prev) => mergeShownAppids(isFresh ? [] : prev, data.recommendedGame));
      setStatus("idle");
    } catch (error) {
      // 조건에 맞는 게임이 없다는 404 는 오류가 아니라 빈 결과로 보여준다
      if (isNoMatchError(error)) {
        setResult({ usedTags: selectedTags, recommendedGame: [], review: [] });
        setStatus("idle");
        return;
      }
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

  const loading = status === "loading";
  const games = result?.recommendedGame ?? [];
  const activeList = activeTab === "include" ? selectedTags : excludedTags;
  const namePrefix = activeTab === "include" ? "tag" : "excluded";
  const includeLabel = selectedTags.length > 0 ? `${t("random.include")} (${selectedTags.length})` : t("random.include");
  const excludeLabel = excludedTags.length > 0 ? `${t("random.exclude")} (${excludedTags.length})` : t("random.exclude");

  return (
    <div className={styles.page}>
      <main className={styles.main}>
        <WorkshopIntro place="explorer" title={t("random.title")} subtitle={t("random.subtitle")} />

        <div className={styles.layout}>
          <div className={styles.leftPanel}>
            <GlassPanel as="div" className={styles.panel}>
              <h2 className={styles.panelTitle}>{t("random.panelTitle")}</h2>

              <div className={styles.tabSwitcher}>
                <button
                  type="button"
                  className={`${styles.tabBtn} ${activeTab === "include" ? styles.tabBtnActive : ""}`}
                  onClick={() => setActiveTab("include")}
                >
                  {includeLabel}
                </button>
                <button
                  type="button"
                  className={`${styles.tabBtn} ${activeTab === "exclude" ? styles.tabBtnActive : ""}`}
                  onClick={() => setActiveTab("exclude")}
                >
                  {excludeLabel}
                </button>
              </div>

              <div className={styles.searchBox}>
                <input
                  type="text"
                  className={styles.searchInput}
                  placeholder={t("random.searchTags")}
                  value={searchTerm}
                  onChange={(e) => setSearchTerm(e.target.value)}
                  aria-label={t("random.searchTagsLabel")}
                />
                {searchTerm ? (
                  <button
                    type="button"
                    className={styles.clearSearchBtn}
                    aria-label={t("random.clearSearch")}
                    onClick={() => setSearchTerm("")}
                  >
                    ×
                  </button>
                ) : null}
              </div>

              {selectedTags.length > 0 || excludedTags.length > 0 ? (
                <div className={styles.selectedBar} aria-label={t("random.selectedTagsLabel")}>
                  <div className={styles.selectedChips}>
                    {selectedTags.map((tag) => (
                      <button
                        key={`inc-${tag}`}
                        type="button"
                        className={`${styles.selectedChip} ${styles.selectedChipInclude}`}
                        aria-label={t("random.removeIncludeTag", { tag })}
                        onClick={() => setSelectedTags((prev) => prev.filter((item) => item !== tag))}
                      >
                        <span>+{tag}</span>
                        <span aria-hidden="true">×</span>
                      </button>
                    ))}
                    {excludedTags.map((tag) => (
                      <button
                        key={`exc-${tag}`}
                        type="button"
                        className={`${styles.selectedChip} ${styles.selectedChipExclude}`}
                        aria-label={t("random.removeExcludeTag", { tag })}
                        onClick={() => setExcludedTags((prev) => prev.filter((item) => item !== tag))}
                      >
                        <span>-{tag}</span>
                        <span aria-hidden="true">×</span>
                      </button>
                    ))}
                  </div>
                  <button
                    type="button"
                    className={styles.clearAllBtn}
                    onClick={() => {
                      setSelectedTags([]);
                      setExcludedTags([]);
                    }}
                  >
                    {t("random.clearAll")}
                  </button>
                </div>
              ) : null}

              {filteredTags.length === 0 ? (
                <p className={styles.noTagsFound}>{t("random.noTagsFound")}</p>
              ) : (
                <div className={styles.tagGrid}>
                  {filteredTags.map((tag) => {
                    const checked = activeList.includes(tag);
                    const id = `${namePrefix}-${tag}`;
                    return (
                      <div key={tag} className={styles.tagItem}>
                        <input
                          type="checkbox"
                          id={id}
                          checked={checked}
                          onChange={() => toggleTag(tag)}
                        />
                        <label htmlFor={id} className={styles.tagLabel}>
                          {tag}
                        </label>
                      </div>
                    );
                  })}
                </div>
              )}
            </GlassPanel>

            <GlassPanel as="div" className={styles.controlsPanel}>
              <MinReviewControl
                id="random-review"
                label={t("common.minReviews")}
                value={review}
                onChange={setReview}
                className={styles.controlItem}
              />
              <div className={styles.controlItem}>
                <label htmlFor="random-korean">{t("common.koreanOnly")}</label>
                <input
                  type="checkbox"
                  id="random-korean"
                  checked={koreanOnly}
                  onChange={(e) => setKoreanOnly(e.target.checked)}
                />
              </div>
              <div className={styles.controlItem}>
                <label htmlFor="random-free">{t("common.freeOnly")}</label>
                <input
                  type="checkbox"
                  id="random-free"
                  checked={freeOnly}
                  onChange={(e) => setFreeOnly(e.target.checked)}
                />
              </div>

              <button type="button" className={styles.submitBtn} onClick={handleSubmit} disabled={loading}>
                {loading ? <span className={styles.spinner} aria-hidden="true" /> : null}
                {t("common.getRecommendations")}
              </button>
            </GlassPanel>
          </div>

          <GlassPanel as="section" ref={resultPanelRef} className={styles.resultPanel} aria-busy={loading}>
            <h2 className={styles.resultTitle}>{t("random.resultTitle")}</h2>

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
                <p>{t("random.noGamesHint")}</p>
              </div>
            ) : result && games.length > 0 ? (
              <RecommendResults
                usedTags={result.usedTags}
                games={games}
                reviews={result.review}
                context="RANDOM"
                reviewOptions={REVIEW_OPTIONS}
                onRecommendAgain={handleRecommendAgain}
                recommendAgainDisabled={loading}
              />
            ) : (
              <div className={styles.notice}>
                <h3>{t("random.ready")}</h3>
                <p>{t("random.readyHint")}</p>
              </div>
            )}
          </GlassPanel>
        </div>
      </main>
    </div>
  );
}
