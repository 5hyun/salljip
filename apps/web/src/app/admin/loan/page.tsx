import type { Metadata } from "next";
import LoanAdmin from "./loan-admin";

export const metadata: Metadata = {
  title: "대출 규정 검토 | 우리 살 집",
  robots: { index: false, follow: false },
};

export default function LoanAdminPage() {
  return <LoanAdmin />;
}
