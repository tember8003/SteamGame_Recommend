import { afterEach, describe, expect, it, vi } from "vitest";
import { scrollToResultsIfBelow } from "../scrollToResults";

const originalInnerHeight = window.innerHeight;
const originalMatchMedia = window.matchMedia;

function setViewportHeight(height: number) {
  Object.defineProperty(window, "innerHeight", { configurable: true, value: height });
}

function setReducedMotion(reduce: boolean) {
  Object.defineProperty(window, "matchMedia", {
    configurable: true,
    value: vi.fn().mockReturnValue({ matches: reduce }),
  });
}

function mockElement(top: number) {
  const scrollIntoView = vi.fn();
  const el = {
    getBoundingClientRect: () => ({ top } as DOMRect),
    scrollIntoView,
  } as unknown as HTMLElement;
  return { el, scrollIntoView };
}

afterEach(() => {
  setViewportHeight(originalInnerHeight);
  Object.defineProperty(window, "matchMedia", { configurable: true, value: originalMatchMedia });
  vi.restoreAllMocks();
});

describe("scrollToResultsIfBelow", () => {
  it("결과 패널 위쪽이 화면 높이의 60%보다 아래(80%)면 부드럽게 이동한다", () => {
    setViewportHeight(1000);
    setReducedMotion(false);
    const { el, scrollIntoView } = mockElement(800);

    scrollToResultsIfBelow(el);

    expect(scrollIntoView).toHaveBeenCalledWith({ block: "start", behavior: "smooth" });
  });

  it("결과 패널 위쪽이 이미 화면 위쪽(10%)이면 움직이지 않는다", () => {
    setViewportHeight(1000);
    setReducedMotion(false);
    const { el, scrollIntoView } = mockElement(100);

    scrollToResultsIfBelow(el);

    expect(scrollIntoView).not.toHaveBeenCalled();
  });

  it("결과 패널 머리가 화면 위로 올라간 상태(top < 0)면 결과 머리로 부드럽게 복귀한다", () => {
    setViewportHeight(1000);
    setReducedMotion(false);
    const { el, scrollIntoView } = mockElement(-240);

    scrollToResultsIfBelow(el);

    expect(scrollIntoView).toHaveBeenCalledWith({ block: "start", behavior: "smooth" });
  });

  it("결과 패널 머리가 화면 위로 올라갔을 때도 움직임 줄이기 설정이면 auto 로 이동한다", () => {
    setViewportHeight(1000);
    setReducedMotion(true);
    const { el, scrollIntoView } = mockElement(-120);

    scrollToResultsIfBelow(el);

    expect(scrollIntoView).toHaveBeenCalledWith({ block: "start", behavior: "auto" });
  });

  it("결과 패널 위쪽이 화면 맨 위(top === 0)에 딱 맞으면 움직이지 않는다", () => {
    setViewportHeight(1000);
    setReducedMotion(false);
    const { el, scrollIntoView } = mockElement(0);

    scrollToResultsIfBelow(el);

    expect(scrollIntoView).not.toHaveBeenCalled();
  });

  it("요소가 null 이어도 오류 없이 끝난다", () => {
    expect(() => scrollToResultsIfBelow(null)).not.toThrow();
  });

  it("움직임 줄이기 설정이면 behavior 를 auto 로 넘긴다", () => {
    setViewportHeight(1000);
    setReducedMotion(true);
    const { el, scrollIntoView } = mockElement(800);

    scrollToResultsIfBelow(el);

    expect(scrollIntoView).toHaveBeenCalledWith({ block: "start", behavior: "auto" });
  });
});
