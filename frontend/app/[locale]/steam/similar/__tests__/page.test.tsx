import { afterEach, describe, expect, it, vi } from "vitest";
import "@testing-library/jest-dom/vitest";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";

// gamesSearch 호출 여부,횟수만 확인하면 되므로 lib/api 전체를 목킹함(이 페이지는 gamesSearch, recommendSimilar 만 씀)
vi.mock("@/lib/api", () => ({
  gamesSearch: vi.fn(),
  recommendSimilar: vi.fn(),
}));
vi.mock("@/lib/scrollToResults", () => ({
  scrollToResultsIfBelow: vi.fn(),
}));

import { gamesSearch, recommendSimilar } from "@/lib/api";
import { scrollToResultsIfBelow } from "@/lib/scrollToResults";
import { LocaleProvider } from "@/lib/i18n/LocaleProvider";
import SimilarRecommendPage from "../SimilarView";

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
  vi.useRealTimers();
});

describe("SimilarRecommendPage 자동완성 경합", () => {
  it('카드에서 고른 게임명을 입력창에 유지한다', () => {
    render(<SimilarRecommendPage initialQuery="Hades" />);
    expect(screen.getByPlaceholderText('Enter game name for recommendations')).toHaveValue('Hades');
  });
  it("디바운스 대기 중 바깥을 클릭해 닫으면, 대기 중이던 타이머가 나중에 발화해도 gamesSearch 를 다시 쏘지 않는다", async () => {
    vi.useFakeTimers();
    vi.mocked(gamesSearch).mockResolvedValue([{ gameName: "Portal 2", headerImage: "img.jpg" }]);

    render(<SimilarRecommendPage />);
    const input = screen.getByPlaceholderText("Enter game name for recommendations");

    fireEvent.change(input, { target: { value: "portal" } });

    // 디바운스(280ms) 가 끝나기 전에 입력창 바깥을 클릭해 자동완성을 닫음
    fireEvent.mouseDown(document.body);

    // 디바운스 시간을 넘겨도 이미 취소됐어야 할 타이머라 gamesSearch 가 호출되면 안 됨
    await vi.advanceTimersByTimeAsync(400);

    expect(gamesSearch).not.toHaveBeenCalled();
  });

  it("디바운스가 끝나 조회가 나간 뒤 바깥을 클릭해 닫으면, 늦게 오는 응답이 목록을 다시 열지 않는다", async () => {
    vi.useFakeTimers();
    let resolveSearch: (items: { gameName: string; headerImage: string }[]) => void = () => {};
    vi.mocked(gamesSearch).mockImplementation(
      () =>
        new Promise((resolve) => {
          resolveSearch = resolve;
        })
    );

    render(<SimilarRecommendPage />);
    const input = screen.getByPlaceholderText("Enter game name for recommendations");

    fireEvent.change(input, { target: { value: "portal" } });

    // 디바운스를 끝내 실제 gamesSearch 호출까지 발생시킴(응답은 아직 도착 전, pending 상태)
    await vi.advanceTimersByTimeAsync(400);
    expect(gamesSearch).toHaveBeenCalledTimes(1);

    // 응답이 오기 전에 바깥을 클릭해 자동완성을 닫음
    fireEvent.mouseDown(document.body);

    // 그 다음에야 늦은 응답이 도착함
    resolveSearch([{ gameName: "Portal 2", headerImage: "img.jpg" }]);
    await Promise.resolve();
    await Promise.resolve();

    expect(screen.queryByText("Portal 2")).not.toBeInTheDocument();
  });

  it("추천 결과가 도착하면 결과 패널로 이동을 한 번 호출한다", async () => {
    vi.mocked(recommendSimilar).mockResolvedValue({
      usedTags: ["Action"],
      recommendedGame: [{ appid: 1, name: "Hades II", headerImage: "h2.jpg" }],
      review: [{ positiveRating: 95 }],
    });

    render(<SimilarRecommendPage initialQuery="Hades" />);
    expect(scrollToResultsIfBelow).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole("button", { name: /get recommendations/i }));
    await waitFor(() => expect(screen.getByText("Hades II")).toBeInTheDocument());

    expect(scrollToResultsIfBelow).toHaveBeenCalledTimes(1);
    expect(scrollToResultsIfBelow).toHaveBeenCalledWith(expect.any(HTMLElement));
  });

  it("indieGames 가 오면 인디 칸을 보여 주고, 없거나 비면 숨긴다", async () => {
    vi.mocked(recommendSimilar).mockResolvedValueOnce({
      usedTags: ["Action"],
      recommendedGame: [{ appid: 1, name: "Hades II", headerImage: "h2.jpg" }],
      review: [{ positiveRating: 95 }],
      indieGames: [
        { game: { appid: 71, name: "Tiny Gem 1", headerImage: "i1.jpg" }, totalReviews: 12, positiveRating: 90 },
        { game: { appid: 72, name: "Tiny Gem 2", headerImage: "i2.jpg" }, totalReviews: 24, positiveRating: 85 },
        { game: { appid: 73, name: "Tiny Gem 3", headerImage: "i3.jpg" }, totalReviews: 8, positiveRating: 88 },
      ],
    });

    render(
      <LocaleProvider locale="ko">
        <SimilarRecommendPage initialQuery="Hades" />
      </LocaleProvider>
    );
    fireEvent.click(screen.getByRole("button", { name: "추천 받기" }));
    await waitFor(() => expect(screen.getByText("덜 알려진 인디")).toBeInTheDocument());
    expect(screen.getByText("Tiny Gem 1")).toBeInTheDocument();
    expect(screen.getByText("리뷰 12개")).toBeInTheDocument();

    cleanup();

    vi.mocked(recommendSimilar).mockResolvedValueOnce({
      usedTags: ["Action"],
      recommendedGame: [{ appid: 1, name: "Hades II", headerImage: "h2.jpg" }],
      review: [{ positiveRating: 95 }],
    });
    render(
      <LocaleProvider locale="ko">
        <SimilarRecommendPage initialQuery="Hades" />
      </LocaleProvider>
    );
    fireEvent.click(screen.getByRole("button", { name: "추천 받기" }));
    await waitFor(() => expect(screen.getByText("Hades II")).toBeInTheDocument());
    expect(screen.queryByText("덜 알려진 인디")).not.toBeInTheDocument();
  });

  it("다시 추천은 위 6개와 인디 3개를 모두 excludeAppids 에 넣고, 다음 응답의 인디가 비면 칸을 숨긴다", async () => {
    const mainSix = [1, 2, 3, 4, 5, 6].map((id) => ({
      appid: id,
      name: `Main ${id}`,
      headerImage: `m${id}.jpg`,
    }));
    const indieThree = [71, 72, 73].map((id) => ({
      game: { appid: id, name: `Indie ${id}`, headerImage: `i${id}.jpg` },
      totalReviews: 15,
      positiveRating: 90,
    }));
    vi.mocked(recommendSimilar)
      .mockResolvedValueOnce({
        usedTags: ["Action"],
        recommendedGame: mainSix,
        review: mainSix.map(() => ({ positiveRating: 90 })),
        indieGames: indieThree,
      })
      .mockResolvedValueOnce({
        usedTags: ["Action"],
        recommendedGame: [{ appid: 11, name: "Next Main", headerImage: "m11.jpg" }],
        review: [{ positiveRating: 92 }],
        indieGames: [],
      });

    render(
      <LocaleProvider locale="ko">
        <SimilarRecommendPage initialQuery="Hades" />
      </LocaleProvider>
    );
    fireEvent.click(screen.getByRole("button", { name: "추천 받기" }));
    await waitFor(() => expect(screen.getByText("덜 알려진 인디")).toBeInTheDocument());

    fireEvent.click(screen.getAllByRole("button", { name: /다시 추천/ })[0]);
    await waitFor(() => expect(screen.getByText("Next Main")).toBeInTheDocument());

    expect(recommendSimilar).toHaveBeenCalledTimes(2);
    expect(vi.mocked(recommendSimilar).mock.calls[1][1].excludeAppids).toEqual(
      expect.arrayContaining([1, 2, 3, 4, 5, 6, 71, 72, 73])
    );
    expect(screen.queryByText("덜 알려진 인디")).not.toBeInTheDocument();
    expect(screen.getByText("Next Main")).toBeInTheDocument();
  });

  it("로딩 중에는 전체 화면 오버레이를 띄우지 않고 버튼 비활성화와 결과 패널 aria-busy 로 표시한다", async () => {
    let resolveReq: (v: { usedTags: string[]; recommendedGame: []; review: [] }) => void = () => {};
    vi.mocked(recommendSimilar).mockImplementation(
      () => new Promise((resolve) => { resolveReq = resolve; })
    );

    const { container } = render(<SimilarRecommendPage initialQuery="Hades" />);
    const submitBtn = screen.getByRole("button", { name: "Get Recommendations" });
    fireEvent.click(submitBtn);

    expect(submitBtn).toBeDisabled();
    expect(screen.queryByText("Please wait a moment")).not.toBeInTheDocument();
    expect(container.querySelector('section[aria-busy="true"]')).not.toBeNull();

    resolveReq({ usedTags: [], recommendedGame: [], review: [] });
    await waitFor(() => expect(submitBtn).not.toBeDisabled());
  });
});
