import { readFile } from "node:fs/promises";
import { join } from "node:path";
import { ImageResponse } from "next/og";

export const alt = "Playalike: Find your next favorite Steam game";
export const size = { width: 1200, height: 630 };
export const contentType = "image/png";

export default async function OpengraphImage({ params }: { params: Promise<{ locale: string }> }) {
  const { locale } = await params;
  const ko = locale === "ko";
  const [background, font] = await Promise.all([
    readFile(join(process.cwd(), "public/images/storefront/sunset.jpg")),
    readFile(join(process.cwd(), "public/fonts/nexon-lv1/NEXONLv1Gothic-Regular.otf")),
  ]);

  return new ImageResponse(
    <div style={{ width: "100%", height: "100%", display: "flex", background: "#242326", fontFamily: "Nexon", color: "#f5d8ae" }}>
      <img src={`data:image/jpeg;base64,${background.toString("base64")}`} alt="" width={1200} height={630}
        style={{ position: "absolute", width: "100%", height: "100%", objectFit: "cover" }} />
      <div style={{ position: "absolute", top: 0, left: 0, width: "100%", height: "100%", display: "flex", background: "linear-gradient(90deg, rgba(24,27,30,0.94), rgba(24,27,30,0.75) 55%, rgba(24,27,30,0.22))" }} />
      <div style={{ display: "flex", flexDirection: "column", justifyContent: "center", padding: "60px 72px", width: "100%" }}>
        <div style={{ display: "flex", alignItems: "center", gap: 18, color: "#ee9e7e", fontSize: 22, letterSpacing: 3 }}>
          <div style={{ width: 12, height: 12, background: "#ee9e7e" }} />
          PLAYALIKE.ONLINE
        </div>
        <div style={{ display: "flex", fontSize: 94, letterSpacing: 5, marginTop: 24 }}>PLAYALIKE</div>
        <div style={{ display: "flex", fontSize: ko ? 40 : 38, color: "#f3e7d6", marginTop: 20 }}>
          {ko ? "좋아하는 게임에서, 다음 취향으로" : "Find your next favorite Steam game"}
        </div>
        <div style={{ display: "flex", fontSize: 23, color: "#c8dfc9", marginTop: 32 }}>
          {ko ? "비슷한 게임 추천 / 취향 분석 / 유사도 그래프" : "Similar games / Player insights / Game connections"}
        </div>
      </div>
    </div>,
    { ...size, fonts: [{ name: "Nexon", data: font, weight: 400, style: "normal" }] },
  );
}
