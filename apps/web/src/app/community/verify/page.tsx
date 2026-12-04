import type { Metadata } from "next";
import { Suspense } from "react";
import VerifyView from "./verify-view";
import "../community.css";

export const metadata: Metadata = { title: "내 단지 인증", robots: { index: false } };

export default function VerifyPage() {
  return <Suspense fallback={<main className="cm-page" />}><VerifyView /></Suspense>;
}
