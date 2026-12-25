import { afterEach, describe, expect, it, vi } from "vitest";
import "@testing-library/jest-dom/vitest";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import GameCard from "../GameCard";
import { LocaleProvider } from "@/lib/i18n/LocaleProvider";
import type { MatchExplanation, SteamApp } from "@/lib/types";

// sgrFeedback 은 실제 fetch 를 태우므로 모듈째 목킹해 호출 인자만 검증함
vi.mock("@/lib/feedback", () => ({
  sgrFeedback: vi.fn(),
}));

import { sgrFeedback } from "@/lib/feedback";

// vitest 는 RTL 자동 cleanup 을 붙이지 않으므로 매 테스트 뒤 DOM 을 직접 비움
afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

const BASE_GAME: SteamApp = {
  appid: 400,
  name: "Portal",
  shortDescription: "중력을 거스르는 퍼즐 게임임",
  headerImage: "https://example.com/portal.jpg",
};

describe("GameCard", () => {
  it("이름과 이미지를 렌더함", () => {
    render(<GameCard game={BASE_GAME} />);

    expect(screen.getByText("Portal")).toBeInTheDocument();
    const image = screen.getByRole("img", { name: "Portal" });
    expect(image).toHaveAttribute("src", BASE_GAME.headerImage);
  });

  it("steamStore 가 있으면 새 탭 스토어 링크를 렌더함", () => {
    const game: SteamApp = { ...BASE_GAME, steamStore: "https://store.steampowered.com/app/400" };
    render(<GameCard game={game} />);

    const link = screen.getByRole("link", { name: /view on steam/i });
    expect(link).toHaveAttribute("href", game.steamStore);
    expect(link).toHaveAttribute("target", "_blank");
    expect(link).toHaveAttribute("rel", "noopener noreferrer");
  });

  it("steamStore 가 없으면 링크를 렌더하지 않음", () => {
    render(<GameCard game={BASE_GAME} />);

    expect(screen.queryByRole("link")).not.toBeInTheDocument();
  });

  it("feedback prop 이 없으면 좋아요,싫어요 버튼을 렌더하지 않음", () => {
    render(<GameCard game={BASE_GAME} />);

    expect(screen.queryByRole("button")).not.toBeInTheDocument();
  });

  it("feedback prop 이 있으면 좋아요,싫어요 버튼을 렌더함", () => {
    render(<GameCard game={BASE_GAME} feedback={{ context: "INPUT", rank: 0 }} />);

    expect(screen.getByRole("button", { name: "Like this game" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Dislike this game" })).toBeInTheDocument();
  });

  it("좋아요 클릭 시 sgrFeedback 을 UP 신호로 호출함", () => {
    render(
      <GameCard
        game={BASE_GAME}
        feedback={{ context: "RANDOM", rank: 2, steamId: "76561198000000000" }}
      />
    );

    fireEvent.click(screen.getByRole("button", { name: "Like this game" }));

    expect(sgrFeedback).toHaveBeenCalledWith(
      BASE_GAME.appid,
      "UP",
      "RANDOM",
      2,
      "76561198000000000"
    );
  });

  it("싫어요 클릭 시 sgrFeedback 을 DOWN 신호로 호출함", () => {
    render(<GameCard game={BASE_GAME} feedback={{ context: "SIMILAR", rank: 1 }} />);

    fireEvent.click(screen.getByRole("button", { name: "Dislike this game" }));

    expect(sgrFeedback).toHaveBeenCalledWith(BASE_GAME.appid, "DOWN", "SIMILAR", 1, undefined);
  });

  it("클릭 즉시(응답을 기다리지 않고) 눌린 버튼을 aria-pressed 로 표시하고, 반대 버튼을 누르면 전환함", () => {
    render(<GameCard game={BASE_GAME} feedback={{ context: "INPUT", rank: 0 }} />);
    const likeBtn = screen.getByRole("button", { name: "Like this game" });
    const dislikeBtn = screen.getByRole("button", { name: "Dislike this game" });

    expect(likeBtn).toHaveAttribute("aria-pressed", "false");
    expect(dislikeBtn).toHaveAttribute("aria-pressed", "false");

    fireEvent.click(likeBtn);
    expect(likeBtn).toHaveAttribute("aria-pressed", "true");
    expect(dislikeBtn).toHaveAttribute("aria-pressed", "false");

    fireEvent.click(dislikeBtn);
    expect(likeBtn).toHaveAttribute("aria-pressed", "false");
    expect(dislikeBtn).toHaveAttribute("aria-pressed", "true");
  });

  it("스토어 링크 클릭 시 CLICK 신호를 보내고 이동은 막지 않음", () => {
    const game: SteamApp = { ...BASE_GAME, steamStore: "https://store.steampowered.com/app/400" };
    render(<GameCard game={game} feedback={{ context: "INPUT", rank: 0 }} />);

    const link = screen.getByRole("link", { name: /view on steam/i });
    // fireEvent.click 의 반환값은 핸들러가 preventDefault 를 호출하지 않으면 true 임(이동이 막히지 않았다는 뜻)
    const notPrevented = fireEvent.click(link);

    expect(sgrFeedback).toHaveBeenCalledWith(game.appid, "CLICK", "INPUT", 0, undefined);
    expect(notPrevented).toBe(true);
  });

  it("discovery 카드에서는 Steam 상점 링크를 details 바깥에 직접 한 번만 노출하고 CLICK 피드백을 보낸다", () => {
    const game: SteamApp = { ...BASE_GAME, steamStore: "https://store.steampowered.com/app/400" };
    const { container } = render(
      <GameCard game={game} discovery feedback={{ context: "SIMILAR", rank: 2 }} />
    );

    const storeLinks = screen.getAllByRole("link", { name: /view on steam/i });
    expect(storeLinks).toHaveLength(1);
    const details = container.querySelector("details");
    expect(details).not.toBeNull();
    // 상점 링크는 details 안쪽에 숨기지 않고 바깥에 직접 노출한다
    expect(details?.contains(storeLinks[0])).toBe(false);

    fireEvent.click(storeLinks[0]);
    expect(sgrFeedback).toHaveBeenCalledWith(game.appid, "CLICK", "SIMILAR", 2, undefined);
  });
});

const EXPLANATION: MatchExplanation = {
  reasons: [
    { code: "IS_FREE", params: {} },
    { code: "WELL_REVIEWED", params: { positivePct: 92, reviewCount: 12000 } },
  ],
  caveats: [{ code: "MOOD_UNAVAILABLE", params: {} }],
};

describe("GameCard 설명", () => {
  it("explanation 이 없으면 설명 영역을 렌더하지 않음", () => {
    render(<GameCard game={BASE_GAME} />);
    expect(screen.queryByText("Free to play")).not.toBeInTheDocument();
  });

  it("explanation 이 있으면 사유 칩과 주의점 문구를 렌더함", () => {
    render(<GameCard game={BASE_GAME} explanation={EXPLANATION} />);
    expect(screen.getByText("Free to play")).toBeInTheDocument();
    expect(screen.getByText("92% positive from 12000 reviews")).toBeInTheDocument();
    expect(
      screen.getByText("Could not match your mood, showing top-quality picks instead")
    ).toBeInTheDocument();
  });

  it("미지 코드는 건너뛰고 화면을 깨지 않음", () => {
    render(
      <GameCard
        game={BASE_GAME}
        explanation={{ reasons: [{ code: "NOPE", params: {} }], caveats: [] }}
      />
    );
    expect(screen.getByText("Portal")).toBeInTheDocument();
  });
  describe("가격과 덱 배지", () => {
    const SALE_GAME: SteamApp = {
      ...BASE_GAME,
      usd: { finalCents: 624, originalCents: 2499, discountPct: 75 },
      krw: { finalCents: 675000, originalCents: 2700000, discountPct: 75 },
      deckCompat: 3,
    };

    it("영어 화면은 달러 할인가와 원래 가격, 덱 검증 배지를 보여 줌", () => {
      render(<GameCard game={SALE_GAME} />);

      expect(screen.getByText("-75%")).toBeInTheDocument();
      expect(screen.getByText("$24.99")).toBeInTheDocument();
      expect(screen.getByText("$6.24")).toBeInTheDocument();
      expect(screen.getByText("Steam Deck Verified")).toBeInTheDocument();
    });

    it("한국어 화면은 원화 가격을 보여 줌", () => {
      render(
        <LocaleProvider locale="ko">
          <GameCard game={SALE_GAME} />
        </LocaleProvider>
      );

      expect(screen.getByText("₩6,750")).toBeInTheDocument();
      expect(screen.getByText("₩27,000")).toBeInTheDocument();
      expect(screen.getByText("스팀 덱 검증됨")).toBeInTheDocument();
    });

    it("할인이 없으면 가격만, 화면 통화 가격이 없으면 가격 줄을 숨김", () => {
      render(<GameCard game={{ ...BASE_GAME, usd: { finalCents: 1999 }, deckCompat: 1 }} />);
      expect(screen.getByText("$19.99")).toBeInTheDocument();
      expect(screen.queryByText(/%$/)).not.toBeInTheDocument();
      expect(screen.queryByText(/Steam Deck/)).not.toBeInTheDocument();
      cleanup();

      render(
        <LocaleProvider locale="ko">
          <GameCard game={{ ...BASE_GAME, usd: { finalCents: 1999 } }} />
        </LocaleProvider>
      );
      expect(screen.queryByText(/\$|₩/)).not.toBeInTheDocument();
    });

    it("무료 게임은 가격 대신 Free 를 보여 줌", () => {
      render(<GameCard game={{ ...BASE_GAME, free: true }} />);
      expect(screen.getByText("Free")).toBeInTheDocument();
    });

    it("badge 가 있으면 배지를 보여 주고 없으면 배지 요소를 그리지 않음", () => {
      const { container } = render(<GameCard game={BASE_GAME} badge="리뷰 12개" />);
      expect(screen.getByText("리뷰 12개")).toBeInTheDocument();
      expect(container.querySelector("[data-slot-badge]")).toHaveTextContent("리뷰 12개");
      cleanup();

      const { container: withoutBadge } = render(<GameCard game={BASE_GAME} />);
      expect(withoutBadge.querySelector("[data-slot-badge]")).toBeNull();
    });
  });
});
