import type { Metadata } from "next";
import MyView from "./my-view";

export const metadata: Metadata = { title: "내 정보", robots: { index: false } };

export default function MyPage() {
  return <MyView />;
}
