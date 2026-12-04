import type { Metadata } from "next";
import AdminCommunity from "./admin-community";
import "../../community/community.css";

export const metadata: Metadata = { title: "커뮤니티 운영", robots: { index: false, follow: false } };

export default function AdminCommunityPage() {
  return <AdminCommunity />;
}
