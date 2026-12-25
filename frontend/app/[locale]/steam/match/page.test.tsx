import { afterEach, describe, expect, it, vi } from "vitest";
import "@testing-library/jest-dom/vitest";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { renderToString } from "react-dom/server";

vi.mock("@/lib/api", () => ({ recommendMatch: vi.fn() }));
vi.mock("@/lib/scrollToResults", () => ({ scrollToResultsIfBelow: vi.fn() }));

import { recommendMatch } from "@/lib/api";
import { scrollToResultsIfBelow } from "@/lib/scrollToResults";
import { LocaleProvider } from "@/lib/i18n/LocaleProvider";
import { ko } from "@/lib/i18n/messages/ko";
import MatchView from "./MatchView";
import MatchPage from "./page";

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe("MatchPage", () => {
  it('같은 화면에서 다시 검색하면 새 검색어로 입력창을 갱신한다', async () => {
    const view = render(await MatchPage({ searchParams: Promise.resolve({ q: 'cozy farm' }) }));
    expect(screen.getByRole('textbox')).toHaveValue('cozy farm');
    view.rerender(await MatchPage({ searchParams: Promise.resolve({ q: 'space adventure' }) }));
    expect(screen.getByRole('textbox')).toHaveValue('space adventure');
  });
  it("rawText 와 구조화 컨트롤이 모두 비면 제출하지 않는다", () => {
    render(<MatchView initialQuery="" />);
    fireEvent.click(screen.getByRole("button", { name: /match/i }));
    expect(recommendMatch).not.toHaveBeenCalled();
  });

  it("rawText 가 있으면 recommendMatch 를 부르고 결과를 렌더한다", async () => {
    vi.mocked(recommendMatch).mockResolvedValue({
      criteria: { nlParseFailed: false },
      games: [{ appid: 1, name: "Alpha", headerImage: "a.jpg" }],
      reviews: [{ positiveRating: 90 }],
      explanations: [{ reasons: [{ code: "IS_FREE", params: {} }], caveats: [] }],
      shortfall: false,
    });

    render(<MatchView initialQuery="" />);
    fireEvent.change(screen.getByLabelText(/describe/i), { target: { value: "cozy co-op" } });
    fireEvent.click(screen.getByRole("button", { name: /match/i }));

    await waitFor(() => expect(screen.getByText("Alpha")).toBeInTheDocument());
    expect(recommendMatch).toHaveBeenCalledTimes(1);
  });

  it("nlParseFailed 면 안내 문구를 함께 보여준다", async () => {
    vi.mocked(recommendMatch).mockResolvedValue({
      criteria: { nlParseFailed: true },
      games: [{ appid: 1, name: "Alpha", headerImage: "a.jpg" }],
      reviews: [{}],
      explanations: [{ reasons: [], caveats: [] }],
      shortfall: false,
    });

    render(<MatchView initialQuery="" />);
    fireEvent.change(screen.getByLabelText(/describe/i), { target: { value: "???" } });
    fireEvent.click(screen.getByRole("button", { name: /match/i }));

    await waitFor(() => expect(screen.getByText(/could not fully read/i)).toBeInTheDocument());
  });

  it("결과가 0건이면 no matches 안내를 보여준다", async () => {
    vi.mocked(recommendMatch).mockResolvedValue({
      criteria: { nlParseFailed: false },
      games: [],
      reviews: [],
      explanations: [],
      shortfall: false,
    });

    render(<MatchView initialQuery="" />);
    fireEvent.change(screen.getByLabelText(/describe/i), { target: { value: "cozy" } });
    fireEvent.click(screen.getByRole("button", { name: /match/i }));

    await waitFor(() => expect(screen.getByText(/no matches/i)).toBeInTheDocument());
  });

  it("429 면 rateLimited 안내를 보여준다", async () => {
    vi.mocked(recommendMatch).mockRejectedValue(
      new Error("POST /api/recommend/match failed: 429")
    );

    render(<MatchView initialQuery="" />);
    fireEvent.change(screen.getByLabelText(/describe/i), { target: { value: "cozy" } });
    fireEvent.click(screen.getByRole("button", { name: /match/i }));

    await waitFor(() => expect(screen.getByText(/too many requests/i)).toBeInTheDocument());
  });

  it("그 밖의 오류는 error 안내를 보여준다", async () => {
    vi.mocked(recommendMatch).mockRejectedValue(new Error("boom"));

    render(<MatchView initialQuery="" />);
    fireEvent.change(screen.getByLabelText(/describe/i), { target: { value: "cozy" } });
    fireEvent.click(screen.getByRole("button", { name: /match/i }));

    await waitFor(() => expect(screen.getByText(/an error occurred/i)).toBeInTheDocument());
  });

  it("다시추천은 이미 나온 appid 를 excludeAppids 로 넘긴다", async () => {
    vi.mocked(recommendMatch).mockResolvedValue({
      criteria: { nlParseFailed: false },
      games: [{ appid: 1, name: "Alpha", headerImage: "a.jpg" }],
      reviews: [{ positiveRating: 90 }],
      explanations: [{ reasons: [{ code: "IS_FREE", params: {} }], caveats: [] }],
      shortfall: false,
    });

    render(<MatchView initialQuery="" />);
    fireEvent.change(screen.getByLabelText(/describe/i), { target: { value: "cozy" } });
    fireEvent.click(screen.getByRole("button", { name: /match/i }));
    await waitFor(() => expect(screen.getByText("Alpha")).toBeInTheDocument());

    // 첫 검색은 제외 없이 나감
    expect(vi.mocked(recommendMatch).mock.calls[0][0].excludeAppids).toBeUndefined();

    fireEvent.click(screen.getAllByRole("button", { name: /recommend again/i })[0]);
    await waitFor(() => expect(recommendMatch).toHaveBeenCalledTimes(2));

    // 다시추천은 방금 본 appid 1 을 제외 집합으로 실어 보냄
    expect(vi.mocked(recommendMatch).mock.calls[1][0].excludeAppids).toEqual([1]);
  });

  it("세션 길이 선택지는 없고 페이로드에도 세션 길이를 싣지 않는다", async () => {
    vi.mocked(recommendMatch).mockResolvedValue({
      criteria: { nlParseFailed: false },
      games: [{ appid: 1, name: "Alpha", headerImage: "a.jpg" }],
      reviews: [{ positiveRating: 90 }],
      explanations: [{ reasons: [], caveats: [] }],
      shortfall: false,
    });

    render(<MatchView initialQuery="" />);
    expect(screen.queryByRole("radio", { name: "Short" })).not.toBeInTheDocument();
    expect(screen.queryByText("Session Length")).not.toBeInTheDocument();

    fireEvent.change(screen.getByLabelText(/describe/i), { target: { value: "cozy" } });
    fireEvent.click(screen.getByRole("button", { name: /match/i }));

    await waitFor(() => expect(recommendMatch).toHaveBeenCalledTimes(1));
    expect(vi.mocked(recommendMatch).mock.calls[0][0]).not.toHaveProperty("sessionLength");
  });

  it("?q= 를 서버에서 읽어 서술 입력창을 채운다", async () => {
    render(await MatchPage({ searchParams: Promise.resolve({ q: ["roguelike", "x"] }) }));
    expect(screen.getByDisplayValue("roguelike")).toBeInTheDocument();
    expect(recommendMatch).not.toHaveBeenCalled();
  });

  it("서버 HTML 에 제목, 프리필, 한국어 문구가 들어 있고 로딩 문구는 없다", async () => {
    const html = renderToString(
      <LocaleProvider locale="ko">{await MatchPage({ searchParams: Promise.resolve({ q: "cozy" }) })}</LocaleProvider>
    );
    expect(html).toContain("<h1");
    expect(html).toContain("cozy");
    expect(html).toContain(ko.match.title);
    expect(html).not.toContain("Loading");
    expect(html).not.toContain("불러오는 중");
  });
  it("세일 필터만 켜도 제출하고, 영어 화면은 달러 예산과 USD 를 보낸다", async () => {
    vi.mocked(recommendMatch).mockResolvedValue({
      criteria: { nlParseFailed: false }, games: [], reviews: [], explanations: [], shortfall: false,
    });

    render(<MatchView initialQuery="" />);
    fireEvent.click(screen.getByLabelText("On Sale Only"));
    fireEvent.change(screen.getByLabelText("Budget (USD)"), { target: { value: "20" } });
    fireEvent.click(screen.getByRole("button", { name: /match/i }));

    await waitFor(() => expect(recommendMatch).toHaveBeenCalledTimes(1));
    expect(vi.mocked(recommendMatch).mock.calls[0][0]).toMatchObject({
      currency: "USD", budgetUsd: 20, budgetKrw: null, onSale: true, deckOk: false, hiddenGem: false,
    });
  });

  it("한국어 화면은 원화 예산과 KRW 를 보내고 덱, 숨은 명작 필터를 싣는다", async () => {
    vi.mocked(recommendMatch).mockResolvedValue({
      criteria: { nlParseFailed: false }, games: [], reviews: [], explanations: [], shortfall: false,
    });

    render(
      <LocaleProvider locale="ko">
        <MatchView initialQuery="" />
      </LocaleProvider>
    );
    fireEvent.change(screen.getByLabelText("예산 (원)"), { target: { value: "20000" } });
    fireEvent.click(screen.getByLabelText("스팀 덱에서 돌아가는 게임만"));
    fireEvent.click(screen.getByLabelText("숨은 명작만"));
    fireEvent.click(screen.getByRole("button", { name: "매칭 받기" }));

    await waitFor(() => expect(recommendMatch).toHaveBeenCalledTimes(1));
    expect(vi.mocked(recommendMatch).mock.calls[0][0]).toMatchObject({
      currency: "KRW", budgetUsd: null, budgetKrw: 20000, onSale: false, deckOk: true, hiddenGem: true,
    });
  });

  it("추천 결과가 도착하면 결과 패널로 이동을 한 번 호출한다", async () => {
    vi.mocked(recommendMatch).mockResolvedValue({
      criteria: { nlParseFailed: false },
      games: [{ appid: 1, name: "Alpha", headerImage: "a.jpg" }],
      reviews: [{ positiveRating: 90 }],
      explanations: [{ reasons: [], caveats: [] }],
      shortfall: false,
    });

    render(<MatchView initialQuery="cozy" />);
    expect(scrollToResultsIfBelow).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole("button", { name: /match/i }));
    await waitFor(() => expect(screen.getByText("Alpha")).toBeInTheDocument());

    expect(scrollToResultsIfBelow).toHaveBeenCalledTimes(1);
    expect(scrollToResultsIfBelow).toHaveBeenCalledWith(expect.any(HTMLElement));
  });
});
