import { Controller, Get, Header, Inject, Param, Req } from '@nestjs/common';
import { Request } from 'express';
import { Pool } from 'pg';
import { clientIp, MissLimiter } from '../../common/miss-limiter';
import { PG_POOL } from '../../infra/database/database.module';

const escape = (s: string) => s.replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]!);

/** Unknown codes per visitor address: someone guessing codes stops learning which ones are real. */
const misses = new MissLimiter(20, 10 * 60_000);

/**
 * Where a shared invite link lands (https://<api>/f/ABC234). Opens the app on the Friends tab
 * with the code filled in when it's installed; otherwise shows the code and the Play Store link.
 */
@Controller('f')
export class InviteController {
  constructor(@Inject(PG_POOL) private readonly db: Pool) {}

  @Get(':code')
  @Header('Content-Type', 'text/html; charset=utf-8')
  @Header('Cache-Control', 'public, max-age=300')
  async invite(@Param('code') raw: string, @Req() req: Request) {
    const code = raw.toUpperCase().replace(/[^A-Z0-9]/g, '').slice(0, 10);
    const ip = clientIp(req);
    // After many unknown codes the page no longer says whose code it is, or whether it exists;
    // a real invite still opens the app, which checks the code when it's added.
    let who: string | null = 'A friend';
    if (!misses.blockedFor(ip)) {
      const { rows } = await this.db.query("SELECT name FROM users WHERE friend_code = $1 AND status = 'active'", [code]);
      if (!rows[0]) misses.miss(ip);
      who = rows[0] ? escape(rows[0].name ?? 'A friend') : null;
    }
    const play = 'https://play.google.com/store/apps/details?id=com.waterbuddy';
    const open = `intent://friend/${code}#Intent;scheme=waterbuddy;package=com.waterbuddy;S.browser_fallback_url=${encodeURIComponent(play)};end`;
    return `<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>Join me on Water Buddy</title>
<style>body{font:17px/1.5 system-ui,sans-serif;color:#1d2b4f;background:#f7f4ee;margin:0;text-align:center}
main{max-width:440px;margin:0 auto;padding:48px 20px}.code{font:700 34px/1 ui-monospace,monospace;letter-spacing:4px;margin:16px 0;padding:14px;background:#fff;border-radius:16px}
a.btn{display:block;margin:12px 0;padding:14px;border-radius:999px;background:#2f7bf5;color:#fff;text-decoration:none;font-weight:700}
a.plain{color:#1f5fd6}</style></head><body><main>
<h1>${who ? `${who} invited you to Water Buddy` : 'Join me on Water Buddy'}</h1>
<p>Drink water with a cute pet, and nudge each other when it's time for a glass.</p>
${who ? `<div class="code">${code}</div><a class="btn" href="${open}">Open in Water Buddy</a>` : '<p>This invite code is no longer valid.</p>'}
<p><a class="plain" href="${play}">Get Water Buddy on Google Play</a></p>
${who ? '<p style="font-size:14px;color:#5b6784">Already have it? Open the app, go to Friends, tap Add friend and enter the code.</p>' : ''}
</main></body></html>`;
  }
}
