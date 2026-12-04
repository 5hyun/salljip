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

const SETTINGS_BOOT = `try{var s=JSON.parse(localStorage.getItem("mompyeon-settings-v1")||"{}");var d=document.documentElement;d.dataset.largeText=s.large?"true":"false";d.dataset.easy=s.easy?"true":"false"}catch(e){}`;

export default function RootLayout({ children }: LayoutProps<"/">) {
  return <html lang="ko" suppressHydrationWarning>
    <head>
      <link rel="preconnect" href="https://cdn.jsdelivr.net" crossOrigin="anonymous" />
      <link rel="stylesheet" href="https://cdn.jsdelivr.net/gh/orioncactus/pretendard@v1.3.9/dist/web/variable/pretendardvariable-dynamic-subset.min.css" />
    </head>
    <body>
      {/* 글자 크게·쉬운 말 설정을 첫 그림 전에 적용해 깜빡임을 막는다(이 기기 localStorage 값만 읽는다). */}
      <script dangerouslySetInnerHTML={{ __html: SETTINGS_BOOT }} />
      {children}
      <Suspense fallback={null}><LoginSheet /></Suspense>
    </body>
  </html>;
}
