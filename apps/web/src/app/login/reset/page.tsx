import type { Metadata } from "next";
import { Suspense } from "react";
import ResetView from "./reset-view";

export const metadata: Metadata = { title: "비밀번호 다시 정하기", robots: { index: false } };

export default function ResetPage() {
  return <Suspense fallback={<main className="acc-page" />}><ResetView /></Suspense>;
}
