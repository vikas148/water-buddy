'use client';

import Link from 'next/link';
import { usePathname } from 'next/navigation';
import { useAuth } from '@/lib/auth';
import { NAV, type AdminRole } from '@/lib/roles';

/** Shows only the sections this role can use (the API enforces the same rules). */
export function Sidebar({ role, email }: { role: AdminRole; email: string }) {
  const pathname = usePathname();
  const { signOut } = useAuth();
  const items = NAV.filter((item) => role === 'owner' || item.roles.includes(role));

  return (
    <nav className="flex w-60 shrink-0 flex-col border-r border-slate-200 bg-white p-4">
      <div className="mb-6 px-2 text-lg font-semibold text-slate-900">Water Buddy Admin</div>
      <div className="flex-1 space-y-1">
        {items.map((item) => {
          const active = item.href === '/' ? pathname === '/' : pathname.startsWith(item.href);
          return (
            <Link
              key={item.href}
              href={item.href}
              className={`block rounded-lg px-3 py-2 text-sm ${active ? 'bg-blue-50 font-medium text-blue-700' : 'text-slate-700 hover:bg-slate-100'}`}
            >
              {item.label}
            </Link>
          );
        })}
      </div>
      <div className="border-t border-slate-200 pt-3 text-xs text-slate-500">
        <div className="truncate" title={email}>{email}</div>
        <div className="capitalize">{role}</div>
        <button onClick={signOut} className="mt-2 text-blue-700 hover:underline">
          Sign out
        </button>
      </div>
    </nav>
  );
}
