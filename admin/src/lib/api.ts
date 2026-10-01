import { API_URL, firebaseAuth } from './auth';

export class ApiError extends Error {
  constructor(readonly status: number, message: string) {
    super(message);
  }
}

/** Calls /admin/* with the signed-in admin's Firebase ID token. */
export async function adminFetch<T>(path: string, init: RequestInit = {}): Promise<T> {
  const user = firebaseAuth().currentUser;
  if (!user) throw new ApiError(401, 'Not signed in');
  const res = await fetch(`${API_URL}/admin${path}`, {
    ...init,
    headers: {
      Authorization: `Bearer ${await user.getIdToken()}`,
      ...(init.body instanceof FormData ? {} : { 'Content-Type': 'application/json' }),
      ...init.headers,
    },
    cache: 'no-store',
  });
  if (!res.ok) {
    let message = `${res.status} ${res.statusText}`;
    try {
      const body = await res.json();
      message = Array.isArray(body.message) ? body.message.join(', ') : (body.message ?? message);
    } catch {
      // not JSON
    }
    throw new ApiError(res.status, message);
  }
  return res.json() as Promise<T>;
}

/** Downloads a file from /admin/* (a CSV export) with the admin's token, and saves it as [filename]. */
export async function adminDownload(path: string, filename: string) {
  const user = firebaseAuth().currentUser;
  if (!user) throw new ApiError(401, 'Not signed in');
  const res = await fetch(`${API_URL}/admin${path}`, { headers: { Authorization: `Bearer ${await user.getIdToken()}` }, cache: 'no-store' });
  if (!res.ok) throw new ApiError(res.status, `${res.status} ${res.statusText}`);
  const url = URL.createObjectURL(await res.blob());
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  a.click();
  URL.revokeObjectURL(url);
}

/** Turns a relative file URL from the API ("/v1/art/files/...") into an absolute one. */
export function assetUrl(url: string): string {
  return url.startsWith('/') ? `${API_URL}${url}` : url;
}
