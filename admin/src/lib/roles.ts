export type AdminRole = 'owner' | 'admin' | 'support' | 'content' | 'analyst';

/** UI-side hints only. The backend enforces roles on every admin route. */
export const NAV: { href: string; label: string; roles: AdminRole[] }[] = [
  { href: '/', label: 'Dashboard', roles: ['owner', 'admin', 'analyst'] },
  { href: '/features', label: 'Feature launches', roles: ['owner', 'admin', 'analyst'] },
  { href: '/experiments', label: 'Experiments', roles: ['owner', 'admin', 'analyst'] },
  { href: '/users', label: 'Users', roles: ['owner', 'admin', 'support'] },
  { href: '/revenue', label: 'Revenue & growth', roles: ['owner', 'admin', 'analyst'] },
  { href: '/waitlist', label: 'Waitlist', roles: ['owner', 'admin', 'analyst', 'support'] },
  { href: '/payments', label: 'Payments', roles: ['owner', 'admin'] },
  { href: '/artwork', label: 'Artwork', roles: ['owner', 'admin', 'content'] },
  { href: '/pets', label: 'Pet catalog', roles: ['owner', 'admin', 'content'] },
  { href: '/messages', label: 'Message packs', roles: ['owner', 'admin', 'content'] },
  { href: '/campaigns', label: 'Campaigns', roles: ['owner', 'admin', 'content'] },
  { href: '/ads', label: 'Ads', roles: ['owner', 'admin', 'analyst'] },
  { href: '/moderation', label: 'Moderation & support', roles: ['owner', 'admin', 'support'] },
  { href: '/logs', label: 'Server logs', roles: ['owner', 'admin', 'support'] },
  { href: '/config', label: 'App config', roles: ['owner', 'admin'] },
  { href: '/admins', label: 'Admins & audit', roles: ['owner'] },
];
