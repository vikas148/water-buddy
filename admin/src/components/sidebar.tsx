import Link from 'next/link';
import { NAV } from '@/lib/roles';

export function Sidebar() {
  return (
    <nav className="w-56 shrink-0 border-r min-h-screen p-4 space-y-1">
      <div className="font-semibold mb-4">Water Buddy Admin</div>
      {NAV.map((item) => (
        <Link key={item.href} href={item.href} className="block rounded px-2 py-1.5 text-sm hover:bg-slate-100">
          {item.label}
        </Link>
      ))}
    </nav>
  );
}
