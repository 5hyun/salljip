import type { Metadata } from "next";
import Link from "next/link";
import { ArrowLeft } from "lucide-react";
import LegalBody from "./legal-body";
import "@/components/account/account.css";

export const metadata: Metadata = { title: "개인정보 처리방침" };

export default function Page() {
  return <main className="acc-page acc-legal">
    <Link href="/" className="acc-back"><ArrowLeft size={18} aria-hidden="true" /> 처음으로</Link>
    <h1>개인정보 처리방침</h1>
    <p className="acc-draft">초안이에요. 법률 검토 전이라 시행일·운영자·연락처가 비어 있어요.</p>
    <LegalBody />
  </main>;
}
