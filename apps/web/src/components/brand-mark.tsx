// 불 켜진 창이 있는 집. app/icon.svg 와 같은 그림이다.
export default function BrandMark({ className = "brand-mark" }: { className?: string }) {
  return <svg className={className} viewBox="0 0 64 64" aria-hidden="true">
    <rect width="64" height="64" rx="18" fill="#F4502E" />
    <path d="M14 30.5 32 15.5l18 15V46a4 4 0 0 1-4 4H18a4 4 0 0 1-4-4z" fill="#fff" />
    <rect x="26.5" y="31" width="11" height="11" rx="2.6" fill="#FFC53D" />
  </svg>;
}
