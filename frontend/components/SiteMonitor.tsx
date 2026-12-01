"use client";

import { useEffect } from "react";
import { installClientErrorReporting } from "@/lib/clientErrors";
import { computeInflow } from "@/lib/inflow";
import { recordLandingVisit } from "@/lib/taste/api";

// 모든 공개 화면에 한 번 붙는 운영 감시, 화면에는 아무것도 그리지 않는다
// 첫 방문은 어느 페이지로 들어오든 세션당 한 번 유입원과 함께 남긴다, 예전에는 홈에서만 남겨 다른 페이지로 바로 들어온 방문이 빠졌음
export default function SiteMonitor() {
  useEffect(() => {
    try {
      recordLandingVisit(computeInflow(new URL(window.location.href), document.referrer));
    } catch {
      recordLandingVisit();
    }
    return installClientErrorReporting();
  }, []);
  return null;
}
