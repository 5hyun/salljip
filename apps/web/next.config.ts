import type { NextConfig } from "next";

// 브라우저는 같은 주소의 /api/* 를 부르고, Next 서버가 내부 API 로 전달한다 (외부엔 웹 포트 하나만 노출)
const apiInternalUrl = process.env.API_INTERNAL_URL ?? "http://localhost:18080";
// 로컬 개발용: 지정하면 지도·실거래 조회만 이 API(예: 매일 수집하는 미니PC)로 보낸다. 나머지는 apiInternalUrl.
const tradeApiInternalUrl = process.env.TRADE_API_INTERNAL_URL;

const nextConfig: NextConfig = {
  cacheComponents: true,
  partialPrefetching: true,
  output: "standalone",
  // 공유 카드 이미지(OG)에 쓰는 한글 글꼴을 standalone 결과물에 같이 넣는다.
  outputFileTracingIncludes: { "/s/[id]/opengraph-image": ["./assets/fonts/**"] },
  // 예전 주소(/map?...)는 지도가 첫 화면이 되면서 / 로 옮겼다. 공유된 링크를 위해 남긴다(쿼리는 그대로 따라감).
  async redirects() {
    return [{ source: "/map", destination: "/", permanent: false }];
  },
  async rewrites() {
    const tradeRoutes = tradeApiInternalUrl
      ? [
          { source: "/api/v1/map/:path*", destination: `${tradeApiInternalUrl}/api/v1/map/:path*` },
          { source: "/api/v1/trades", destination: `${tradeApiInternalUrl}/api/v1/trades` },
        ]
      : [];
    return [...tradeRoutes, { source: "/api/:path*", destination: `${apiInternalUrl}/api/:path*` }];
  },
};

export default nextConfig;
