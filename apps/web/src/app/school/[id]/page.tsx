import type { Metadata } from "next";
import { Suspense } from "react";
import SchoolDetailView from "@/components/school/school-detail";

export const metadata: Metadata = { title: "학교 정보" };
type Params = Promise<{ id: string }>;

export default function SchoolPage({ params }: { params: Params }) {
  return <Suspense fallback={<div className="screen-loading">불러오는 중…</div>}><Inner params={params} /></Suspense>;
}
async function Inner({ params }: { params: Params }) {
  const { id } = await params;
  return <SchoolDetailView id={id} />;
}
