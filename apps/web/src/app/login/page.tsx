import type { Metadata } from "next";
import { Suspense } from "react";
import LoginView from "./login-view";

export const metadata: Metadata = { title: "로그인", robots: { index: false } };

export default function LoginPage() {
  return <Suspense fallback={<main className="acc-page" />}><LoginView /></Suspense>;
}
