import { afterEach, describe, expect, it, vi } from "vitest";
import "@testing-library/jest-dom/vitest";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import RecommendResults from "../RecommendResults";
import type { ReviewResponse, SteamApp } from "@/lib/types";

vi.mock("@/lib/feedback", () => ({ sgrFeedback: vi.fn() }));

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

const GAMES: SteamApp[] = [
  { appid: 1, name: "Hades", headerImage: "h.jpg" },
  { appid: 2, name: "Dead Cells", headerImage: "dc.jpg" },
];
const REVIEWS: ReviewResponse[] = [{ positiveRating: 98 }, { positiveRating: 96 }];
const OPTS = { showHeader: false, showRatingBar: true, showReviewText: false };

describe("RecommendResults", () => {
  it("결과 헤더 오른쪽과 하단에 다시 추천 버튼을 모두 두고, 두 버튼 모두 콜백을 호출한다", () => {
    const onAgain = vi.fn();
    render(
      <RecommendResults
        usedTags={["Roguelike", "Action"]}
        games={GAMES}
        reviews={REVIEWS}
        context="SIMILAR"
        reviewOptions={OPTS}
        onRecommendAgain={onAgain}
      />
    );

    const buttons = screen.getAllByRole("button", { name: /recommend again/i });
    expect(buttons).toHaveLength(2);

    fireEvent.click(buttons[0]);
    fireEvent.click(buttons[1]);
    expect(onAgain).toHaveBeenCalledTimes(2);
  });

  it("사용한 태그가 없어도 상단과 하단 다시 추천 버튼을 모두 렌더한다", () => {
    const onAgain = vi.fn();
    render(
      <RecommendResults
        usedTags={[]}
        games={GAMES}
        reviews={REVIEWS}
        context="RANDOM"
        reviewOptions={OPTS}
        onRecommendAgain={onAgain}
        recommendAgainDisabled
      />
    );

    const buttons = screen.getAllByRole("button", { name: /recommend again/i });
    expect(buttons).toHaveLength(2);
    expect(buttons[0]).toBeDisabled();
    expect(buttons[1]).toBeDisabled();
  });
});
