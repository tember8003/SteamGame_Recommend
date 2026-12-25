import { afterEach, describe, expect, it, vi } from "vitest";
import "@testing-library/jest-dom/vitest";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import MinReviewControl from "../MinReviewControl";

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe("MinReviewControl", () => {
  it("숫자 입력칸과 최소 리뷰 수 프리셋 칩을 렌더하고 현재 값과 일치하는 칩을 표시한다", () => {
    const onChange = vi.fn();
    render(<MinReviewControl id="test-review" label="Min Reviews" value={1000} onChange={onChange} />);

    expect(screen.getByLabelText("Min Reviews")).toHaveValue(1000);
    expect(screen.getByRole("button", { name: "1,000" })).toHaveAttribute("aria-pressed", "true");
    expect(screen.getByRole("button", { name: "50" })).toHaveAttribute("aria-pressed", "false");
    expect(screen.getByRole("button", { name: "100" })).toHaveAttribute("aria-pressed", "false");
    expect(screen.getByRole("button", { name: "500" })).toHaveAttribute("aria-pressed", "false");
    expect(screen.getByRole("button", { name: "5,000" })).toHaveAttribute("aria-pressed", "false");
  });

  it("프리셋 칩을 누르거나 숫자를 직접 입력하면 onChange 를 호출한다", () => {
    const onChange = vi.fn();
    render(<MinReviewControl id="test-review" label="Min Reviews" value={1000} onChange={onChange} />);

    fireEvent.click(screen.getByRole("button", { name: "500" }));
    expect(onChange).toHaveBeenCalledWith(500);

    fireEvent.change(screen.getByLabelText("Min Reviews"), { target: { value: "250" } });
    expect(onChange).toHaveBeenCalledWith(250);
  });
});
