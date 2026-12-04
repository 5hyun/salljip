import type { Metadata } from "next";
import { Suspense } from "react";
import CommunityView from "./community-view";
import "./community.css";

export const metadata: Metadata = { title: "커뮤니티", description: "이사·학교·육아·대출 이야기를 이웃과 나눠요." };

export default function CommunityPage() {
  return <Suspense fallback={<main className="cm-page" />}><CommunityView /></Suspense>;
}
