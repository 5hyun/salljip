import { readFile } from "node:fs/promises";
import { join } from "node:path";
import { ImageResponse } from "next/og";
import type { Share } from "@/lib/complex";
import { serverGet } from "@/lib/server-api";
import { shareSummary } from "@/lib/share-text";

export const alt = "맘편한 우리집 공유 카드";
export const size = { width: 1200, height: 630 };
export const contentType = "image/png";

/** 카톡 등에 붙는 한 장 요약 이미지. 개인 금액은 만든 사람이 보이기를 고른 경우에만 들어 있다. */
export default async function Image({ params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  const font = await readFile(join(process.cwd(), "assets/fonts/Pretendard-Bold.otf"));
  const share = await serverGet<Share>(`/api/v1/shares/${encodeURIComponent(id)}`);
  const s = share ? shareSummary(share) : { title: "맘편한 우리집", lines: ["실거래가로 보는 우리 동네 집값"], note: "" };
  return new ImageResponse(
    <div style={{ width: "100%", height: "100%", display: "flex", flexDirection: "column", justifyContent: "space-between", padding: 64, background: "#fff7f3", fontFamily: "Pretendard" }}>
      <div style={{ display: "flex", alignItems: "center", gap: 16, color: "#f4502e", fontSize: 34 }}>
        <div style={{ width: 52, height: 52, borderRadius: 14, background: "#f4502e", display: "flex" }} />
        맘편한 우리집
      </div>
      <div style={{ display: "flex", flexDirection: "column", gap: 18 }}>
        <div style={{ fontSize: 58, color: "#1f1b18", lineHeight: 1.2 }}>{s.title}</div>
        {s.lines.slice(0, 4).map((l) => <div key={l} style={{ fontSize: 40, color: "#3a3531" }}>{l}</div>)}
      </div>
      <div style={{ fontSize: 26, color: "#655e58" }}>{s.note}</div>
    </div>,
    { ...size, fonts: [{ name: "Pretendard", data: font, style: "normal", weight: 700 }] },
  );
}
