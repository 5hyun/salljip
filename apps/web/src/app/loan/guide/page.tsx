import type { Metadata } from "next";
import LoanGuide from "./loan-guide";
import "../loan.css";

export const metadata: Metadata = {
  title: "대출 가이드 | 우리 살 집",
  description: "디딤돌·보금자리론·신생아 특례·은행 주택담보대출이 어떻게 다른지, LTV·DTI·DSR이 무엇인지 쉬운 말로 정리했어요.",
};

export default function LoanGuidePage() {
  return <LoanGuide />;
}
