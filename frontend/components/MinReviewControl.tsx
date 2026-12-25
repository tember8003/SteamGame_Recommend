"use client";

import { useT } from "@/lib/i18n/useT";
import styles from "./MinReviewControl.module.css";

// 메인 추천 풀이 리뷰 50개 이상부터 시작하므로 자주 쓰는 기준값을 프리셋으로 둔다
export const MIN_REVIEW_PRESETS = [50, 100, 500, 1000, 5000] as const;

// 숫자 직접 입력과 빠른 선택 프리셋 칩을 함께 제공하는 최소 리뷰 수 컨트롤이다
export default function MinReviewControl({
  id,
  label,
  value,
  onChange,
  className,
}: {
  id: string;
  label: string;
  value: number;
  onChange: (next: number) => void;
  className?: string;
}) {
  const t = useT();

  return (
    <div className={className}>
      <div className={styles.topRow}>
        <label htmlFor={id}>{label}</label>
        <input
          type="number"
          id={id}
          min={0}
          max={100000}
          value={value}
          onChange={(e) => onChange(Number(e.target.value))}
        />
      </div>
      <div className={styles.presets} role="group" aria-label={t("common.reviewPresets")}>
        {MIN_REVIEW_PRESETS.map((preset) => (
          <button
            key={preset}
            type="button"
            className={styles.presetChip}
            aria-pressed={value === preset}
            onClick={() => onChange(preset)}
          >
            {preset.toLocaleString("en-US")}
          </button>
        ))}
      </div>
    </div>
  );
}
