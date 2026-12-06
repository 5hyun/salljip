import type { Metadata, Viewport } from "next";
import "./globals.css";
import "./screens.css";
import { Suspense } from "react";
import LoginSheet from "@/components/account/login-sheet";

const SITE_NAME = "맘편한 우리집";
const SITE_DESCRIPTION = "국토교통부 실거래가로 보는 단지·동네 시세. 그때 그 돈이면 지금 얼마일지, 사는 것과 전세를 숫자로 나란히 봐요.";

export const metadata: Metadata = {
  // 공유 이미지 주소를 절대 경로로 만들 때 쓴다. 공개 주소가 정해지면 NEXT_PUBLIC_SITE_URL 로 넣는다.
  metadataBase: process.env.NEXT_PUBLIC_SITE_URL ? new URL(process.env.NEXT_PUBLIC_SITE_URL) : undefined,
  title: {
    default: `${SITE_NAME} · 실거래가로 보는 우리 동네 집값`,
    template: `%s | ${SITE_NAME}`,
  },
  description: SITE_DESCRIPTION,
  applicationName: SITE_NAME,
  appleWebApp: { title: SITE_NAME },
  openGraph: {
    title: `${SITE_NAME} · 실거래가로 보는 우리 동네 집값`,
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
  return <html lang="ko" suppressHydrationWarning>
    <head>
      <link rel="preconnect" href="https://cdn.jsdelivr.net" crossOrigin="anonymous" />
      <link rel="stylesheet" href="https://cdn.jsdelivr.net/gh/sun-typeface/SUIT@2/fonts/variable/woff2/SUIT-Variable.css" />
    </head>
    <body>
      {children}
      <Suspense fallback={null}><LoginSheet /></Suspense>
    </body>
  </html>;
}
