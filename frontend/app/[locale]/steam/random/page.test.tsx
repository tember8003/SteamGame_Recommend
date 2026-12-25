import { afterEach, describe, expect, it, vi } from "vitest";
import "@testing-library/jest-dom/vitest";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";

vi.mock("@/lib/api", () => ({
  recommendRandom: vi.fn(),
}));
vi.mock("@/lib/scrollToResults", () => ({
  scrollToResultsIfBelow: vi.fn(),
}));

import { recommendRandom } from "@/lib/api";
import { scrollToResultsIfBelow } from "@/lib/scrollToResults";
import { LocaleProvider } from "@/lib/i18n/LocaleProvider";
import RandomRecommendPage from "./page";

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe("RandomRecommendPage 태그 검색", () => {
  it("2.5 로 검색하면 2.5D 태그를 고를 수 있다", () => {
    render(<RandomRecommendPage />);
    fireEvent.change(screen.getByRole("textbox"), { target: { value: "2.5" } });

    expect(screen.getByRole("checkbox", { name: "2.5D" })).toBeInTheDocument();
  });

  it("포함과 제외 탭에 선택 개수를 표시하고, 선택 칩 개별 삭제와 전체 초기화를 지원한다", () => {
    render(
      <LocaleProvider locale="ko">
        <RandomRecommendPage />
      </LocaleProvider>
    );

    fireEvent.click(screen.getByRole("checkbox", { name: "Action" }));
    fireEvent.click(screen.getByRole("checkbox", { name: "RPG" }));
    expect(screen.getByRole("button", { name: "포함 (2)" })).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "제외" }));
    fireEvent.click(screen.getByRole("checkbox", { name: "Horror" }));
    expect(screen.getByRole("button", { name: "제외 (1)" })).toBeInTheDocument();

    // 선택된 태그 칩에서 개별 삭제
    fireEvent.click(screen.getByRole("button", { name: "Action 포함 태그 제거" }));
    expect(screen.getByRole("button", { name: "포함 (1)" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Action 포함 태그 제거" })).not.toBeInTheDocument();

    // 전체 초기화로 포함과 제외를 한 번에 비운다
    fireEvent.click(screen.getByRole("button", { name: "전체 초기화" }));
    expect(screen.getByRole("button", { name: "포함" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "제외" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "전체 초기화" })).not.toBeInTheDocument();
  });

  it("한쪽 탭에서 태그를 고르면 반대쪽 목록에서는 자동으로 뺀다", async () => {
    vi.mocked(recommendRandom).mockResolvedValue({
      usedTags: ["RPG"],
      recommendedGame: [{ appid: 1, name: "Hades", headerImage: "h.jpg" }],
      review: [{ positiveRating: 98 }],
    });

    render(<RandomRecommendPage />);
    fireEvent.click(screen.getByRole("checkbox", { name: "Action" }));
    fireEvent.click(screen.getByRole("checkbox", { name: "RPG" }));
    expect(screen.getByRole("button", { name: "Include (2)" })).toBeInTheDocument();

    // 제외 탭에서 Action 을 고르면 포함 목록에서 Action 이 자동으로 빠진다
    fireEvent.click(screen.getByRole("button", { name: "Exclude" }));
    fireEvent.click(screen.getByRole("checkbox", { name: "Action" }));
    expect(screen.getByRole("button", { name: "Include (1)" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Exclude (1)" })).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Get Recommendations" }));
    await waitFor(() =>
      expect(recommendRandom).toHaveBeenCalledWith(
        ["RPG"],
        expect.objectContaining({ excludedTag: ["Action"] })
      )
    );

    // 반대로 포함 탭에서 Action 을 다시 고르면 제외 목록에서 Action 이 빠진다
    fireEvent.click(screen.getByRole("button", { name: "Include (1)" }));
    fireEvent.click(screen.getByRole("checkbox", { name: "Action" }));
    expect(screen.getByRole("button", { name: "Include (2)" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Exclude" })).toBeInTheDocument();
  });
});

describe("RandomRecommendPage 결과 없음 처리", () => {
  it("404 는 오류가 아니라 맞는 게임 없음 안내로 보여준다", async () => {
    vi.mocked(recommendRandom).mockRejectedValue(new Error("POST /api/recommend/random failed: 404"));

    render(<RandomRecommendPage />);
    fireEvent.click(screen.getByRole("button", { name: "Get Recommendations" }));

    expect(await screen.findByText("No games found")).toBeInTheDocument();
    expect(screen.getByText("Try different tag combinations!")).toBeInTheDocument();
    expect(screen.queryByText("An error occurred")).not.toBeInTheDocument();
  });

  it("그 밖의 실패는 그대로 오류로 보여준다", async () => {
    vi.mocked(recommendRandom).mockRejectedValue(new Error("POST /api/recommend/random failed: 500"));

    render(<RandomRecommendPage />);
    fireEvent.click(screen.getByRole("button", { name: "Get Recommendations" }));

    expect(await screen.findByText("An error occurred")).toBeInTheDocument();
  });

  it("추천 결과가 도착하면 결과 패널로 스크롤 복귀를 호출한다", async () => {
    vi.mocked(recommendRandom).mockResolvedValue({
      usedTags: ["Action"],
      recommendedGame: [{ appid: 1, name: "Hades", headerImage: "h.jpg" }],
      review: [{ positiveRating: 98, reviewSummary: "Overwhelmingly Positive" }],
    });

    render(<RandomRecommendPage />);
    fireEvent.click(screen.getByRole("button", { name: "Get Recommendations" }));
    await waitFor(() => expect(screen.getByText("Hades")).toBeInTheDocument());

    expect(scrollToResultsIfBelow).toHaveBeenCalledTimes(1);
    expect(scrollToResultsIfBelow).toHaveBeenCalledWith(expect.any(HTMLElement));
  });

  it("로딩 중에는 전체 화면 오버레이를 띄우지 않고 버튼 비활성화와 결과 패널 aria-busy 로 표시한다", async () => {
    let resolveReq: (v: { usedTags: string[]; recommendedGame: []; review: [] }) => void = () => {};
    vi.mocked(recommendRandom).mockImplementation(
      () => new Promise((resolve) => { resolveReq = resolve; })
    );

    const { container } = render(<RandomRecommendPage />);
    const submitBtn = screen.getByRole("button", { name: "Get Recommendations" });
    fireEvent.click(submitBtn);

    expect(submitBtn).toBeDisabled();
    expect(screen.queryByText("Please wait a moment")).not.toBeInTheDocument();
    const resultPanel = container.querySelector('section[aria-busy="true"]');
    expect(resultPanel).not.toBeNull();

    resolveReq({ usedTags: [], recommendedGame: [], review: [] });
    await waitFor(() => expect(submitBtn).not.toBeDisabled());
  });
});
