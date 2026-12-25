import { afterEach, describe, expect, it } from "vitest";
import "@testing-library/jest-dom/vitest";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import ReviewPanel from "../ReviewPanel";
import { LocaleProvider } from "@/lib/i18n/LocaleProvider";
import { en } from "@/lib/i18n/messages/en";
import { ko } from "@/lib/i18n/messages/ko";

afterEach(() => {
  cleanup();
});

const OPTS = { showHeader: false, showRatingBar: false, showReviewText: false };

describe("ReviewPanel", () => {
  it("긍정 비율과 종합 평가 두 통계만 보여 준다", () => {
    const { container } = render(
      <ReviewPanel review={{ positiveRating: 91, reviewSummary: "Very Positive" }} options={OPTS} />
    );

    expect(screen.getByText("91%")).toBeInTheDocument();
    expect(screen.getByText(en.review.positiveRating)).toBeInTheDocument();
    expect(screen.getByText("Very Positive")).toBeInTheDocument();
    expect(screen.getByText(en.review.overallRating)).toBeInTheDocument();
    // 플레이 시간 통계는 데이터가 비어 있어 더는 그리지 않는다
    expect(screen.queryByText("Pos Hours")).not.toBeInTheDocument();
    expect(container.textContent).not.toMatch(/\dh\b/);
  });

  // Steam 리뷰 원문에는 서식 태그(BBCode)가 섞여 와서 지우지 않으면 [b]...[/b] 가 그대로 보인다
  const TEXT_OPTS = { showHeader: false, showRatingBar: false, showReviewText: true };

  it("리뷰 원문의 Steam 서식 태그를 지우고 글자만 보여 준다", () => {
    const { container } = render(
      <ReviewPanel review={{ positiveRating: 98, positiveReview: "Yes, [b]it's good![/b]" }} options={TEXT_OPTS} />
    );
    expect(screen.getByText("Yes, it's good!")).toBeInTheDocument();
    expect(container.textContent).not.toContain("[b]");
  });

  // 태그를 지우기 전에 자르면 태그 글자 수까지 150자에 들어가고, 태그가 반쯤 잘려 남을 수 있다
  it("미리보기 길이는 태그를 지운 뒤의 글자 수로 판단한다", () => {
    const visible = "a".repeat(145);
    render(<ReviewPanel review={{ positiveRating: 90, positiveReview: `[b]${visible}[/b]` }} options={TEXT_OPTS} />);
    expect(screen.getByText(visible)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: en.review.showMore })).not.toBeInTheDocument();
  });

  it("서식만 있던 리뷰는 빈 칸으로 그리지 않는다", () => {
    render(
      <ReviewPanel
        review={{ positiveRating: 90, positiveReview: "[img]https://a.example/x.png[/img]", negativeReview: "too short" }}
        options={TEXT_OPTS}
      />
    );
    expect(screen.queryByText(en.review.positiveReview)).not.toBeInTheDocument();
    expect(screen.getByText("too short")).toBeInTheDocument();
  });

  it("showReviewText 가 true 일 때 리뷰 원문을 native details 로 기본 접어 두고, 새 리뷰가 오면 다시 접힌다", () => {
    const { container, rerender } = render(
      <LocaleProvider locale="ko">
        <ReviewPanel
          review={{ positiveRating: 95, positiveReview: "아주 재미있는 게임", negativeReview: "조금 짧음" }}
          options={TEXT_OPTS}
        />
      </LocaleProvider>
    );

    const details = container.querySelector("details") as HTMLDetailsElement | null;
    expect(details).not.toBeNull();
    expect(details?.open).toBe(false);
    expect(screen.getByText(ko.review.viewUserReviews)).toBeInTheDocument();

    // 사용자가 details 를 펼친 상태에서 새 추천 결과가 오면 다시 접힌 상태로 돌아와야 한다
    if (details) {
      details.open = true;
      fireEvent(details, new Event("toggle"));
    }
    expect(details?.open).toBe(true);

    rerender(
      <LocaleProvider locale="ko">
        <ReviewPanel
          review={{ positiveRating: 88, positiveReview: "다른 게임의 긍정 리뷰", negativeReview: "다른 단점" }}
          options={TEXT_OPTS}
        />
      </LocaleProvider>
    );

    const nextDetails = container.querySelector("details") as HTMLDetailsElement | null;
    expect(nextDetails).not.toBeNull();
    expect(nextDetails?.open).toBe(false);
  });

  it("표시할 리뷰 원문이 없으면 details 토글도 그리지 않는다", () => {
    const { container } = render(
      <ReviewPanel
        review={{ positiveRating: 90, positiveReview: "[img]https://a.example/x.png[/img]" }}
        options={TEXT_OPTS}
      />
    );
    expect(container.querySelector("details")).toBeNull();
  });
});
