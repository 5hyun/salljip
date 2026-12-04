import type { Metadata } from "next";
import { Suspense } from "react";
import ComplexDetailView from "@/components/complex/complex-detail";

export const metadata: Metadata = { title: "단지 시세", description: "국토교통부 실거래가로 보는 단지 시세·거래 내역·가까운 학교" };

type Params = Promise<{ id: string }>;

export default function ComplexPage({ params }: { params: Params }) {
  return <Suspense fallback={<div className="screen-loading">단지를 불러오는 중…</div>}><WithId params={params} /></Suspense>;
}

async function WithId({ params }: { params: Params }) {
  const { id } = await params;
  return <ComplexDetailView id={id} />;
}
