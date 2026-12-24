"use client";

import { useEffect, useRef, useState } from "react";
import WorkshopIntro from "@/components/WorkshopIntro";
import GlassPanel from "@/components/ui/GlassPanel";
import MatchResults from "@/components/MatchResults";
import { type ReviewDisplayOptions } from "@/components/ReviewPanel";
import { useT } from "@/lib/i18n/useT";
import { useLocale } from "@/lib/i18n/LocaleProvider";
import { currencyFor } from "@/lib/price";
import { recommendMatch } from "@/lib/api";
import { mergeShownAppids, toExcludeAppids } from "@/lib/reroll";
import { scrollToResultsIfBelow } from "@/lib/scrollToResults";
import type { MatchResult } from "@/lib/types";
import styles from "./page.module.css";

// input 페이지와 같은 리뷰 섹션 구성(제목 있음, 추천율 막대 있음, 원문 없음)
const REVIEW_OPTIONS: ReviewDisplayOptions = {
  showHeader: true,
  showRatingBar: true,
  showReviewText: false,
};

type Status = "idle" | "loading" | "error" | "rateLimited";

// 429 응답은 lib/api.ts 가 `POST ... failed: 429` 형태의 메시지로 던지므로 여기서 상태코드만 골라냄
function isRateLimitError(error: unknown): boolean {
  return error instanceof Error && /\b429\b/.test(error.message);
}

// /match 엔드포인트를 노출하는 화면, 자연어 서술 + 구조화 제약으로 요청을 만들고 게임마다 사유/주의점을 보여줌
export default function MatchView({ initialQuery }: { initialQuery: string }) {
  const t = useT();
  // 예산 입력과 세일 판정은 화면 언어의 통화를 따름, 한국어는 원화
  const currency = currencyFor(useLocale());
  // 서버가 읽어 준 ?q= 를 서술 박스 초기값으로만 씀, 자동 제출은 하지 않음
  const [rawText, setRawText] = useState(initialQuery);
  const [budget, setBudget] = useState("");
  const [onSale, setOnSale] = useState(false);
  const [deckOk, setDeckOk] = useState(false);
  const [hiddenGem, setHiddenGem] = useState(false);
  const [players, setPlayers] = useState("");
  const [review, setReview] = useState(100);
  const [koreanOnly, setKoreanOnly] = useState(false);
  const [freeOnly, setFreeOnly] = useState(false);

  const [result, setResult] = useState<MatchResult | null>(null);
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

  // 서술, 예산, 인원이나 세일, 덱, 숨은 명작 필터 중 하나라도 있으면 유효한 요청임
  // 필터만 켜고 보내면 백엔드가 리뷰 많은 순 풀에서 좋아요 취향으로 뽑아 '세일 중 내 취향' 목록이 됨
  const hasPrimary =
    rawText.trim().length > 0 ||
    budget.trim() !== "" ||
    players.trim() !== "" ||
    onSale ||
    deckOk ||
    hiddenGem;

  // isFresh 가 true 면 새 검색(이전에 나온 게임을 제외하지 않음), false 면 다시추천(누적된 appid 를 제외함)
  async function runMatch(isFresh: boolean) {
    if (!hasPrimary) {
      setInvalid(true);
      textRef.current?.focus();
      setTimeout(() => setInvalid(false), 2000);
      return;
    }

    setStatus("loading");
    try {
      const data = await recommendMatch({
        rawText: rawText.trim(),
        budgetUsd: currency === "USD" && budget.trim() !== "" ? Number(budget) : null,
        budgetKrw: currency === "KRW" && budget.trim() !== "" ? Number(budget) : null,
        currency,
        onSale,
        deckOk,
        hiddenGem,
        players: players.trim() === "" ? null : Number(players),
        review,
        korean: koreanOnly,
        free: freeOnly,
        excludeAppids: isFresh ? undefined : toExcludeAppids(shownAppids),
      });
      setResult(data);
      setShownAppids((prev) => mergeShownAppids(isFresh ? [] : prev, data.games));
      setStatus("idle");
    } catch (error) {
      setResult(null);
      setStatus(isRateLimitError(error) ? "rateLimited" : "error");
    }
  }

  function handleSubmit() {
    void runMatch(true);
  }

  function handleRecommendAgain() {
    void runMatch(false);
  }

  const loading = status === "loading";
  const games = result?.games ?? [];

  return (
    <div className={styles.page}>


      <main className={styles.main}>
        <WorkshopIntro place="explorer" title={t("match.title")} subtitle={t("match.subtitle")} />

        <div className={styles.layout}>
          <GlassPanel as="aside" className={styles.panel}>
            <h2 className={styles.panelTitle}>{t("match.panelTitle")}</h2>

            <div className={styles.field}>
              <label className={styles.label} htmlFor="match-text">
                {t("match.describeLabel")}
              </label>
              <textarea
                id="match-text"
                ref={textRef}
                className={`${styles.textarea} ${invalid ? styles.invalid : ""}`}
                placeholder={t("match.describePlaceholder")}
                value={rawText}
                onChange={(e) => setRawText(e.target.value)}
              />
            </div>

            <div className={styles.controls}>
              <h3 className={styles.controlsTitle}>{t("match.constraints")}</h3>
              <div className={styles.controlItem}>
                <label htmlFor="match-budget">{t("match.budget")}</label>
                <input
                  type="number"
                  id="match-budget"
                  min={0}
                  step={currency === "KRW" ? 1000 : 1}
                  placeholder={t("common.any")}
                  value={budget}
                  onChange={(e) => setBudget(e.target.value)}
                />
              </div>
              <div className={styles.controlItem}>
                <label htmlFor="match-players">{t("match.players")}</label>
                <input
                  type="number"
                  id="match-players"
                  min={1}
                  placeholder={t("common.any")}
                  value={players}
                  onChange={(e) => setPlayers(e.target.value)}
                />
              </div>
              <div className={styles.controlItem}>
                <label htmlFor="match-review">{t("match.minReviews")}</label>
                <input
                  type="number"
                  id="match-review"
                  min={0}
                  max={100000}
                  value={review}
                  onChange={(e) => setReview(Number(e.target.value))}
                />
              </div>
              <div className={styles.controlItem}>
                <label htmlFor="match-korean">{t("match.koreanOnly")}</label>
                <input
                  type="checkbox"
                  id="match-korean"
                  checked={koreanOnly}
                  onChange={(e) => setKoreanOnly(e.target.checked)}
                />
              </div>
              <div className={styles.controlItem}>
                <label htmlFor="match-free">{t("match.freeOnly")}</label>
                <input
                  type="checkbox"
                  id="match-free"
                  checked={freeOnly}
                  onChange={(e) => setFreeOnly(e.target.checked)}
                />
              </div>
              <div className={styles.controlItem}>
                <label htmlFor="match-sale">{t("match.onSale")}</label>
                <input
                  type="checkbox"
                  id="match-sale"
                  checked={onSale}
                  onChange={(e) => setOnSale(e.target.checked)}
                />
              </div>
              <div className={styles.controlItem}>
                <label htmlFor="match-deck">{t("match.deckOk")}</label>
                <input
                  type="checkbox"
                  id="match-deck"
                  checked={deckOk}
                  onChange={(e) => setDeckOk(e.target.checked)}
                />
              </div>
              <div className={styles.controlItem}>
                <label htmlFor="match-gem">{t("match.hiddenGem")}</label>
                <input
                  type="checkbox"
                  id="match-gem"
                  checked={hiddenGem}
                  onChange={(e) => setHiddenGem(e.target.checked)}
                />
              </div>
            </div>

            <button type="button" className={styles.submitBtn} onClick={handleSubmit} disabled={loading}>
              {loading ? <span className={styles.spinner} aria-hidden="true" /> : null}
              {t("match.submit")}
            </button>
          </GlassPanel>

          <GlassPanel as="section" ref={resultPanelRef} className={styles.resultPanel}>
            <div className={styles.resultHeader}>
              <h2 className={styles.resultTitle}>{t("match.resultTitle")}</h2>
              <p className={styles.resultSubtitle}>{t("match.resultSubtitle")}</p>
            </div>

            {status === "error" ? (
              <div className={styles.notice}>
                <h3>{t("match.errorTitle")}</h3>
                <p>{t("match.errorHint")}</p>
              </div>
            ) : status === "rateLimited" ? (
              <div className={styles.notice}>
                <h3>{t("match.rateTitle")}</h3>
                <p>{t("match.rateHint")}</p>
              </div>
            ) : result && games.length === 0 ? (
              <div className={styles.notice}>
                <h3>{t("match.noMatch")}</h3>
                <p>{t("match.noMatchHint")}</p>
              </div>
            ) : result && games.length > 0 ? (
              <>
                {result.criteria.nlParseFailed ? (
                  <p className={styles.parseNotice}>
                    {t("match.parseFailed")}
                  </p>
                ) : null}
                <MatchResults
                  games={games}
                  reviews={result.reviews}
                  explanations={result.explanations}
                  shortfall={result.shortfall}
                  reviewOptions={REVIEW_OPTIONS}
                  onRecommendAgain={handleRecommendAgain}
                  recommendAgainDisabled={loading}
                />
              </>
            ) : (
              <div className={styles.notice}>
                <h3>{t("match.ready")}</h3>
                <p>{t("match.readyHint")}</p>
              </div>
            )}
          </GlassPanel>
        </div>
      </main>
    </div>
  );
}
