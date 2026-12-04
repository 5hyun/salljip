import type { Metadata } from "next";
import { Suspense } from "react";
import WriteView from "./write-view";
import "../community.css";

export const metadata: Metadata = { title: "글쓰기", robots: { index: false } };

export default function WritePage() {
  return <Suspense fallback={<main className="cm-page" />}><WriteView /></Suspense>;
}
