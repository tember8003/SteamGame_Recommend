// 한 칸으로 쌓인 배치에서 결과 패널이 화면 높이의 60%보다 아래에 있을 때만 결과 머리로 이동함
// 두 칸 배치에서는 결과 패널이 이미 화면 위쪽에 보여 불필요하게 스크롤하지 않음, 초점은 옮기지 않음
export function scrollToResultsIfBelow(el: HTMLElement | null): void {
  if (!el || typeof window === "undefined") {
    return;
  }
  if (el.getBoundingClientRect().top <= window.innerHeight * 0.6) {
    return;
  }
  const prefersReduced = window.matchMedia?.("(prefers-reduced-motion: reduce)").matches ?? false;
  el.scrollIntoView?.({ block: "start", behavior: prefersReduced ? "auto" : "smooth" });
}
