import type { Metadata } from "next";
import { Suspense } from "react";
import WelcomeView from "./welcome-view";

export const metadata: Metadata = { title: "가입", robots: { index: false } };

export default function WelcomePage() {
  return <Suspense fallback={<main className="acc-page" />}><WelcomeView /></Suspense>;
}
