'use client';

import { AuthProvider, useAuth } from '@/lib/auth';
import { Sidebar } from './sidebar';

/** Everything behind Google sign-in; signed-out visitors only see the sign-in card. */
export function AppShell({ children }: { children: React.ReactNode }) {
  return (
    <AuthProvider>
      <Gate>{children}</Gate>
    </AuthProvider>
  );
}

function Gate({ children }: { children: React.ReactNode }) {
  const { state, signIn } = useAuth();

  if (state.status === 'loading') {
    return <div className="flex min-h-screen w-full items-center justify-center text-slate-500">Loading…</div>;
  }

  if (state.status === 'signed-out') {
    return (
      <div className="flex min-h-screen w-full items-center justify-center bg-slate-50 p-4">
        <div className="w-full max-w-sm rounded-2xl bg-white p-8 shadow-sm ring-1 ring-slate-200">
          <h1 className="text-2xl font-semibold text-slate-900">Water Buddy Admin</h1>
          <p className="mt-2 text-sm text-slate-600">Sign in with the Google account the owner added as an admin.</p>
          {state.error && <p className="mt-4 rounded-lg bg-red-50 p-3 text-sm text-red-700">{state.error}</p>}
          <button
            onClick={signIn}
            className="mt-6 w-full rounded-full bg-blue-600 px-4 py-2.5 font-medium text-white hover:bg-blue-700"
          >
            Sign in with Google
          </button>
        </div>
      </div>
    );
  }

  return (
    <div className="flex min-h-screen w-full">
      <Sidebar role={state.admin.role} email={state.admin.email} />
      <main className="min-w-0 flex-1 bg-slate-50 p-8">{children}</main>
    </div>
  );
}
