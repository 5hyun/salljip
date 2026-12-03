import type { Metadata } from "next";
import { Suspense } from "react";
import LoanCalculator from "./loan-calculator";
import "./loan.css";

export const metadata: Metadata = {
  title: "대출 계산기 | 우리 살 집",
  description: "공개된 규정으로 디딤돌·보금자리론·신생아 특례·은행 주택담보대출의 예상 한도와 월 상환액을 계산해요. 대출 승인 판정이 아니에요.",
};

export default function LoanPage() {
  return <Suspense fallback={<main className="loan-page"><p className="loan-loading">계산기를 준비하는 중…</p></main>}>
    <LoanCalculator />
  </Suspense>;
}
