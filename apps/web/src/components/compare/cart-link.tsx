"use client";

import Link from "next/link";
import { Layers } from "lucide-react";
import { useLocalJson } from "@/components/account/use-local";
import { CMP_KEY } from "@/lib/account";

/** 비교함에 담긴 단지가 있으면 작은 링크로만 알려 준다(팝업 없음). */
export default function CartLink() {
  const ids = useLocalJson<string[]>(CMP_KEY, []);
  if (ids.length === 0) return null;
  return <Link href="/compare/cart" className="cart-link"><Layers size={16} aria-hidden="true" />비교함 보기 ({ids.length}/3)</Link>;
}
