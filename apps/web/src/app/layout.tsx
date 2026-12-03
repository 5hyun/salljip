import type { Metadata, Viewport } from "next";
import "./globals.css";

const SITE_NAME = "우리 살 집";
const SITE_DESCRIPTION = "실제 거래된 가격으로 보는 우리 동네 집값. 지금 살 수 있는 집과, 그때 그 돈으로 살 수 있었던 집을 지도에서 찾아보세요.";

export const metadata: Metadata = {
  // 공유 이미지 주소를 절대 경로로 만들 때 쓴다. 공개 주소가 정해지면 NEXT_PUBLIC_SITE_URL 로 넣는다.
  metadataBase: process.env.NEXT_PUBLIC_SITE_URL ? new URL(process.env.NEXT_PUBLIC_SITE_URL) : undefined,
  title: {
    default: `${SITE_NAME} — 우리 가족, 어디서 살까?`,
    template: `%s | ${SITE_NAME}`,
  },
  description: SITE_DESCRIPTION,
  applicationName: SITE_NAME,
  appleWebApp: { title: SITE_NAME },
  openGraph: {
    title: `${SITE_NAME} — 우리 가족, 어디서 살까?`,
    description: SITE_DESCRIPTION,
    siteName: SITE_NAME,
    locale: "ko_KR",
    type: "website",
  },
  twitter: { card: "summary_large_image" },
};

export const viewport: Viewport = {
  themeColor: "#ffffff",
};

export default function RootLayout({ children }: LayoutProps<"/">) {
  return <html lang="ko">
    <head>
      <link rel="preconnect" href="https://cdn.jsdelivr.net" crossOrigin="anonymous" />
      <link rel="stylesheet" href="https://cdn.jsdelivr.net/gh/orioncactus/pretendard@v1.3.9/dist/web/variable/pretendardvariable-dynamic-subset.min.css" />
    </head>
    <body>{children}</body>
  </html>;
}
