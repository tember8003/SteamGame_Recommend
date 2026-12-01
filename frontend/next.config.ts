import type { NextConfig } from "next";
import { securityHeaders } from "./lib/securityHeaders";

// 모든 경로에 보안 헤더를 붙인다, API 주소는 빌드 때의 NEXT_PUBLIC_API_BASE 를 connect-src 에 넣는다
const nextConfig: NextConfig = {
  async headers() {
    return [
      {
        source: "/(.*)",
        headers: securityHeaders(process.env.NEXT_PUBLIC_API_BASE, process.env.NODE_ENV === "development"),
      },
    ];
  },
};

export default nextConfig;
