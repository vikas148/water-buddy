'use client';

import { initializeApp, getApps } from 'firebase/app';
import { GoogleAuthProvider, getAuth, onAuthStateChanged, signInWithPopup, signOut, type Auth, type User } from 'firebase/auth';
import { createContext, useCallback, useContext, useEffect, useState } from 'react';
import type { AdminRole } from './roles';

const firebaseConfig = {
  apiKey: process.env.NEXT_PUBLIC_FIREBASE_API_KEY,
  authDomain: process.env.NEXT_PUBLIC_FIREBASE_AUTH_DOMAIN,
  projectId: process.env.NEXT_PUBLIC_FIREBASE_PROJECT_ID,
};

let auth: Auth | undefined;

/**
 * Firebase Auth, started on first use in the browser. Starting it when the module loads
 * would also run it while Next.js pre-renders pages at build time, where there is no config.
 */
export function firebaseAuth(): Auth {
  auth ??= getAuth(getApps()[0] ?? initializeApp(firebaseConfig));
  return auth;
}

export interface Admin {
  email: string;
  role: AdminRole;
}

type AuthState =
  | { status: 'loading' }
  | { status: 'signed-out'; error?: string }
  | { status: 'signed-in'; user: User; admin: Admin };

interface AuthContextValue {
  state: AuthState;
  signIn: () => Promise<void>;
  signOut: () => Promise<void>;
}

const AuthContext = createContext<AuthContextValue | null>(null);

/**
 * Google sign-in through Firebase. Being signed in to Google isn't enough: the backend
 * must also list the email in admin_users, which /admin/me confirms.
 */
export function AuthProvider({ children }: { children: React.ReactNode }) {
  const [state, setState] = useState<AuthState>({ status: 'loading' });

  useEffect(
    () =>
      onAuthStateChanged(firebaseAuth(), async (user) => {
        if (!user) {
          setState((s) => ({ status: 'signed-out', error: s.status === 'signed-out' ? s.error : undefined }));
          return;
        }
        try {
          const res = await fetch(`${API_URL}/admin/me`, { headers: { Authorization: `Bearer ${await user.getIdToken()}` } });
          if (!res.ok) throw new Error(res.status === 403 ? `${user.email} is not an admin. Ask the owner to add you.` : `Sign-in failed (${res.status})`);
          setState({ status: 'signed-in', user, admin: (await res.json()) as Admin });
        } catch (e) {
          await signOut(firebaseAuth());
          setState({ status: 'signed-out', error: e instanceof Error ? e.message : 'Sign-in failed' });
        }
      }),
    [],
  );

  const signIn = useCallback(async () => {
    try {
      await signInWithPopup(firebaseAuth(), new GoogleAuthProvider());
    } catch (e) {
      setState({ status: 'signed-out', error: e instanceof Error ? e.message : 'Sign-in was cancelled' });
    }
  }, []);

  const doSignOut = useCallback(() => signOut(firebaseAuth()), []);

  return <AuthContext.Provider value={{ state, signIn, signOut: doSignOut }}>{children}</AuthContext.Provider>;
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth must be used inside AuthProvider');
  return ctx;
}

export const API_URL = (process.env.NEXT_PUBLIC_API_URL ?? 'http://localhost:8080').replace(/\/$/, '');
