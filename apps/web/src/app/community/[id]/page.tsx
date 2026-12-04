import type { Metadata } from "next";
import { Suspense } from "react";
import PostView from "./post-view";
import "../community.css";

export const metadata: Metadata = { title: "커뮤니티 글" };

export default function PostPage() {
  return <Suspense fallback={<main className="cm-page" />}><PostView /></Suspense>;
}
