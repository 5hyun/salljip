import type { Metadata } from "next";
import CartView from "@/components/compare/cart-view";

export const metadata: Metadata = { title: "비교함" };

export default function CartPage() {
  return <CartView />;
}
