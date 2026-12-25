// 결과 패널 머리가 화면 높이의 60%보다 아래로 밀렸거나, 하단 버튼으로 인해 화면 위로 올라갔을 때만 결과 머리로 이동한다
// 결과 패널이 이미 화면 위쪽(0 이상 60% 이하)에 보이면 불필요하게 움직이지 않으며, 초점은 옮기지 않는다
export function scrollToResultsIfBelow(el: HTMLElement | null): void {
  if (!el || typeof window === "undefined") {
    return;
  }
  const { top } = el.getBoundingClientRect();
  const isAboveViewport = top < 0;
  const isBelowThreshold = top > window.innerHeight * 0.6;
  if (!isAboveViewport && !isBelowThreshold) {
    return;
  }
  const prefersReduced = window.matchMedia?.("(prefers-reduced-motion: reduce)").matches ?? false;
  el.scrollIntoView?.({ block: "start", behavior: prefersReduced ? "auto" : "smooth" });
}
