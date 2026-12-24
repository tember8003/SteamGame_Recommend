import { afterEach, describe, expect, it, vi } from "vitest";
import "@testing-library/jest-dom/vitest";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { LocaleProvider } from "@/lib/i18n/LocaleProvider";
import type { IndiePick } from "@/lib/types";

vi.mock("@/lib/feedback", () => ({
  sgrFeedback: vi.fn(),
}));

import { sgrFeedback } from "@/lib/feedback";
import IndieSlot from "../IndieSlot";

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

function pick(appid: number, totalReviews: number, positiveRating?: number | null): IndiePick {
  return {
    game: {
      appid,
      name: `Indie ${appid}`,
      shortDescription: `Description ${appid}`,
      headerImage: `https://example.com/${appid}.jpg`,
      steamStore: `https://store.steampowered.com/app/${appid}`,
    },
    totalReviews,
    positiveRating,
  };
}

describe("IndieSlot", () => {
  it("picks 가 비면 아무것도 그리지 않는다", () => {
    const { container } = render(
      <LocaleProvider locale="ko">
        <IndieSlot picks={[]} rankOffset={6} />
      </LocaleProvider>
    );

    expect(container).toBeEmptyDOMElement();
  });

  it("3개면 제목, 안내 문구, 카드 3장, 리뷰 수 배지를 그린다", () => {
    render(
      <LocaleProvider locale="ko">
        <IndieSlot
          picks={[pick(71, 12, 91.5), pick(72, 31, 84), pick(73, 5, 100)]}
          rankOffset={6}
        />
      </LocaleProvider>
    );

    expect(screen.getByRole("heading", { name: "덜 알려진 인디" })).toBeInTheDocument();
    expect(screen.getByText("리뷰가 아직 적어 검증이 덜 된 게임입니다")).toBeInTheDocument();
    expect(screen.getByText("Indie 71")).toBeInTheDocument();
    expect(screen.getByText("Indie 72")).toBeInTheDocument();
    expect(screen.getByText("Indie 73")).toBeInTheDocument();
    expect(screen.getByText("리뷰 12개")).toBeInTheDocument();
    expect(screen.getByText("리뷰 31개")).toBeInTheDocument();
    expect(screen.getByText("리뷰 5개")).toBeInTheDocument();
  });

  it("카드의 피드백은 SIMILAR 맥락과 rankOffset 부터 이어진 순위로 보낸다", () => {
    render(
      <LocaleProvider locale="ko">
        <IndieSlot picks={[pick(71, 12, 90), pick(72, 20, 80)]} rankOffset={6} />
      </LocaleProvider>
    );

    const likeButtons = screen.getAllByRole("button", { name: "이 게임 좋아요" });
    fireEvent.click(likeButtons[0]);
    fireEvent.click(likeButtons[1]);

    expect(sgrFeedback).toHaveBeenNthCalledWith(1, 71, "UP", "SIMILAR", 6, undefined);
    expect(sgrFeedback).toHaveBeenNthCalledWith(2, 72, "UP", "SIMILAR", 7, undefined);
  });

  it("positiveRating 이 있으면 긍정 비율 막대를 그리고, 없으면 리뷰 패널을 그리지 않는다", () => {
    render(
      <LocaleProvider locale="ko">
        <IndieSlot picks={[pick(71, 12, 91.5), pick(72, 18, null), pick(73, 9, undefined)]} rankOffset={6} />
      </LocaleProvider>
    );

    expect(screen.getByText("91.5%")).toBeInTheDocument();
    expect(screen.getAllByText("긍정 비율")).toHaveLength(1);
  });
});
