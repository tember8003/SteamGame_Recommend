import { afterEach, describe, expect, it } from "vitest";
import "@testing-library/jest-dom/vitest";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { LocaleProvider } from "@/lib/i18n/LocaleProvider";
import SteamHubPage from "../page";

afterEach(() => cleanup());

describe("SteamHubPage", () => {
  it("기능별 분류에서 아홉 개 도구를 고를 수 있다", () => {
    render(<LocaleProvider locale="ko"><SteamHubPage /></LocaleProvider>);
    for (const name of ["게임 추천", "취향과 플레이 기록", "미니게임"]) {
      expect(screen.getByRole("region", { name })).toBeVisible();
    }
    expect(screen.getByRole("heading", { name: "모든 기능", level: 1 })).toBeVisible();
    expect(screen.queryByText(/취향 점술소|게임 탐색소|플레이 기록관|달빛 마을/)).toBeNull();
    expect(screen.getByRole("main").querySelector("img")).toBeNull();
    expect(screen.getByRole("main").querySelectorAll("a")).toHaveLength(9);
    expect(screen.getByRole("link", { name: /라이브러리 분석/ })).toHaveAttribute("href", "/ko/library");
  });
  it("미니게임만 표시하고 전체 메뉴로 돌아온다", () => {
    render(<LocaleProvider locale="ko"><SteamHubPage /></LocaleProvider>);
    expect(screen.getByRole("link", { name: /비슷한 게임 찾기/ })).toHaveAccessibleDescription("좋아하는 게임과 태그가 비슷한 게임을 찾아요");
    fireEvent.click(screen.getByRole("button", { name: "미니게임" }));
    expect(screen.getByRole("status")).toHaveTextContent(/미니게임\s*1/);
    expect(screen.getByRole("link", { name: /게임 월드컵/ })).toBeVisible();
    expect(screen.queryByRole("link", { name: /라이브러리 분석/ })).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "전체" }));
    expect(screen.getByRole("status")).toHaveTextContent(/전체\s*9/);
    expect(screen.getByRole("link", { name: /라이브러리 분석/ })).toBeVisible();
  });
  it.each(["ko", "en"] as const)("%s 화면에 리뷰 맞히기 카드를 노출하지 않는다", (locale) => {
    render(<LocaleProvider locale={locale}><SteamHubPage /></LocaleProvider>);
    expect(screen.queryByRole("link", { name: /리뷰 맞히기|review guess/i })).toBeNull();
  });

  it("match 페이지로 가는 카드를 렌더한다", () => {
    render(
      <LocaleProvider locale="en">
        <SteamHubPage />
      </LocaleProvider>
    );
    const link = screen.getByRole("link", { name: /find your match/i });
    expect(link).toHaveAttribute("href", "/en/steam/match");
  });

  it("한국어 화면의 카드는 /ko 주소로 간다", () => {
    render(
      <LocaleProvider locale="ko">
        <SteamHubPage />
      </LocaleProvider>
    );
    expect(screen.getByRole("link", { name: /조건 맞춤 추천/ })).toHaveAttribute("href", "/ko/steam/match");
  });
});
