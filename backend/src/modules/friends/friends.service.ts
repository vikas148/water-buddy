import { BadRequestException, ConflictException, ForbiddenException, HttpException, HttpStatus, Inject, Injectable, NotFoundException } from '@nestjs/common';
import { randomInt } from 'node:crypto';
import { Pool } from 'pg';
import { MissLimiter } from '../../common/miss-limiter';
import { PG_POOL } from '../../infra/database/database.module';
import { ProgressService } from '../logs/progress.service';
import { PushService } from '../notifications/push';

/** No 0/O or 1/I, so codes survive being read out loud. */
const CODE_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
const CODE_LENGTH = 6;
const MAX_FRIENDS = 100;

/** Wrong codes allowed per account before a pause: plenty for typos, far too few for guessing. */
export const CODE_MISS_LIMITS = { max: 10, windowMs: 15 * 60_000 };

export const NUDGE_LIMITS = {
  /** One nudge per friend per hour. */
  perPairMinutes: 60,
  /** Nobody gets more than this many a day, from everyone together. */
  receivedPerDay: 10,
  sentPerDay: 30,
};

/** Quiet hours when the friend hasn't told us their own wake and sleep times. */
const DEFAULT_WAKE = '07:00';
const DEFAULT_SLEEP = '22:00';

const NUDGE_LINES = [
  'Time for a glass of water! 💧',
  'Your pond looks thirsty. Sip with me?',
  'Water break! I just had one 🥤',
  'Splash! Drink up, buddy.',
];

/** Thrown with the seconds until the next nudge is allowed, so the app can show a timer. */
class TooSoon extends HttpException {
  constructor(message: string, retryAfterSeconds: number) {
    super({ statusCode: 429, message, retryAfterSeconds }, HttpStatus.TOO_MANY_REQUESTS);
  }
}

const pair = (a: string, b: string) => (a < b ? [a, b] : [b, a]);

@Injectable()
export class FriendsService {
  /** Wrong friend codes per account. */
  private readonly codeMisses = new MissLimiter(CODE_MISS_LIMITS.max, CODE_MISS_LIMITS.windowMs);

  constructor(
    @Inject(PG_POOL) private readonly db: Pool,
    private readonly progress: ProgressService,
    private readonly push: PushService,
  ) {}

  /** The user's friend code (made on first use) and name. */
  async me(userId: string) {
    const { rows } = await this.db.query('SELECT friend_code, name FROM users WHERE id = $1', [userId]);
    let code: string | null = rows[0]?.friend_code ?? null;
    for (let attempt = 0; !code && attempt < 5; attempt++) {
      const candidate = Array.from({ length: CODE_LENGTH }, () => CODE_ALPHABET[randomInt(CODE_ALPHABET.length)]).join('');
      const res = await this.db.query(
        `UPDATE users SET friend_code = $2 WHERE id = $1 AND friend_code IS NULL
         AND NOT EXISTS (SELECT 1 FROM users WHERE friend_code = $2) RETURNING friend_code`,
        [userId, candidate],
      );
      code = res.rows[0]?.friend_code ?? (await this.db.query('SELECT friend_code FROM users WHERE id = $1', [userId])).rows[0].friend_code;
    }
    return { code, name: rows[0]?.name ?? null };
  }

  async list(userId: string) {
    const { rows } = await this.db.query(
      `SELECT u.id, u.name, u.active_pet,
              (SELECT max(created_at) FROM nudges n WHERE n.from_user = $1 AND n.to_user = u.id) AS nudged_at,
              (SELECT max(created_at) FROM nudges n WHERE n.from_user = u.id AND n.to_user = $1) AS nudged_me_at
       FROM friendships f
       JOIN users u ON u.id = CASE WHEN f.user_a = $1 THEN f.user_b ELSE f.user_a END
       WHERE (f.user_a = $1 OR f.user_b = $1) AND f.status = 'accepted' AND u.status = 'active'
       ORDER BY lower(COALESCE(u.name, '')), u.id`,
      [userId],
    );
    const today = await this.progress.today(rows.map((r) => r.id));
    const now = Date.now();
    return rows.map((r) => {
      const t = today.get(r.id) ?? { ml: 0, goalMl: 2000 };
      const nextNudge = r.nudged_at ? new Date(r.nudged_at).getTime() + NUDGE_LIMITS.perPairMinutes * 60_000 : 0;
      return {
        id: r.id,
        name: r.name ?? 'A friend',
        pet: r.active_pet,
        todayMl: t.ml,
        goalMl: t.goalMl,
        percent: t.goalMl > 0 ? Math.min(100, Math.round((t.ml / t.goalMl) * 100)) : 0,
        canNudgeAt: nextNudge > now ? new Date(nextNudge).toISOString() : null,
        nudgedMeAt: r.nudged_me_at,
      };
    });
  }

  /**
   * Adding by code makes you friends straight away: sharing the code is the invitation. So wrong
   * codes are limited, or someone could try codes until they land on a stranger.
   */
  async add(userId: string, rawCode: string) {
    const wait = this.codeMisses.blockedFor(userId);
    if (wait) throw new TooSoon('Too many wrong codes. Check the code with your friend and try again in a few minutes.', wait);
    const code = rawCode.trim().toUpperCase().replace(/[^A-Z0-9]/g, '');
    const { rows } = await this.db.query("SELECT id FROM users WHERE friend_code = $1 AND status = 'active'", [code]);
    const friend = rows[0]?.id as string | undefined;
    if (!friend) {
      this.codeMisses.miss(userId);
      throw new NotFoundException('No one has that code. Check it and try again.');
    }
    if (friend === userId) throw new BadRequestException("That's your own code!");
    const [a, b] = pair(userId, friend);
    const existing = await this.db.query('SELECT status FROM friendships WHERE user_a = $1 AND user_b = $2', [a, b]);
    if (existing.rows[0]?.status === 'blocked') throw new ForbiddenException("You can't add this person.");
    if (!existing.rows[0]) {
      const count = await this.db.query(
        "SELECT count(*)::int AS n FROM friendships WHERE (user_a = $1 OR user_b = $1) AND status = 'accepted'",
        [userId],
      );
      if (count.rows[0].n >= MAX_FRIENDS) throw new ConflictException(`You can have up to ${MAX_FRIENDS} friends.`);
      await this.db.query("INSERT INTO friendships (user_a, user_b, status) VALUES ($1, $2, 'accepted') ON CONFLICT DO NOTHING", [a, b]);
    }
    return (await this.list(userId)).find((f) => f.id === friend);
  }

  private async friendship(userId: string, friendId: string) {
    const [a, b] = pair(userId, friendId);
    const { rows } = await this.db.query('SELECT status FROM friendships WHERE user_a = $1 AND user_b = $2', [a, b]);
    return rows[0]?.status as string | undefined;
  }

  async remove(userId: string, friendId: string) {
    const [a, b] = pair(userId, friendId);
    await this.db.query("DELETE FROM friendships WHERE user_a = $1 AND user_b = $2 AND status = 'accepted'", [a, b]);
    return { removed: true };
  }

  /** Unfriends and stops them adding you again. */
  async block(userId: string, friendId: string) {
    const [a, b] = pair(userId, friendId);
    await this.db.query(
      `INSERT INTO friendships (user_a, user_b, status, blocked_by) VALUES ($1, $2, 'blocked', $3)
       ON CONFLICT (user_a, user_b) DO UPDATE SET status = 'blocked', blocked_by = $3`,
      [a, b, userId],
    );
    return { blocked: true };
  }

  async report(userId: string, reportedId: string, reason: string, details: string | undefined, block: boolean) {
    if (reportedId === userId) throw new BadRequestException("You can't report yourself");
    const exists = await this.db.query('SELECT 1 FROM users WHERE id = $1', [reportedId]);
    if (!exists.rows[0]) throw new NotFoundException();
    await this.db.query('INSERT INTO reports (reporter, reported, reason, details) VALUES ($1, $2, $3, $4)', [
      userId,
      reportedId,
      reason,
      details?.trim() || null,
    ]);
    if (block) await this.block(userId, reportedId);
    return { reported: true };
  }

  /**
   * A pond two friends share: it's only as full as the one who's furthest behind, so it fills
   * up only when both drink. The shared streak counts days you both reached your goals.
   */
  async sharedPond(userId: string, friendId: string) {
    if ((await this.friendship(userId, friendId)) !== 'accepted') throw new NotFoundException('Not friends');
    const [today, people, days] = await Promise.all([
      this.progress.today([userId, friendId]),
      this.db.query('SELECT id, name, active_pet FROM users WHERE id = ANY($1::uuid[])', [[userId, friendId]]),
      this.db.query<{ day: string }>(
        `SELECT to_char(a.day, 'YYYY-MM-DD') AS day FROM daily_totals a
         JOIN daily_totals b ON b.day = a.day AND b.user_id = $2 AND b.met
         WHERE a.user_id = $1 AND a.met ORDER BY a.day`,
        [userId, friendId],
      ),
    ]);
    const side = (id: string) => {
      const u = people.rows.find((r) => r.id === id);
      const t = today.get(id) ?? { ml: 0, goalMl: 2000 };
      const percent = t.goalMl > 0 ? Math.min(100, Math.round((t.ml / t.goalMl) * 100)) : 0;
      return { name: u?.name ?? 'A friend', pet: u?.active_pet ?? 'koi', ml: t.ml, goalMl: t.goalMl, percent };
    };
    const me = side(userId);
    const friend = side(friendId);
    // Runs of consecutive shared days; the current one must reach yesterday or today (UTC is
    // close enough here: both friends' days are already in their own time zones).
    let best = 0;
    let run = 0;
    let prev: number | null = null;
    for (const d of days.rows) {
      const n = Date.parse(d.day) / 86_400_000;
      run = prev !== null && n === prev + 1 ? run + 1 : 1;
      best = Math.max(best, run);
      prev = n;
    }
    const todayN = Math.floor(Date.now() / 86_400_000);
    const current = prev !== null && todayN - prev <= 1 ? run : 0;
    return { me, friend, level: Math.min(me.percent, friend.percent), streak: { current, best } };
  }

  async nudge(userId: string, friendId: string) {
    if ((await this.friendship(userId, friendId)) !== 'accepted') throw new NotFoundException('Not friends');
    const { rows } = await this.db.query(
      `SELECT
         (SELECT max(created_at) FROM nudges WHERE from_user = $1 AND to_user = $2) AS last_pair,
         (SELECT count(*)::int FROM nudges WHERE to_user = $2 AND created_at > now() - interval '24 hours') AS received,
         (SELECT count(*)::int FROM nudges WHERE from_user = $1 AND created_at > now() - interval '24 hours') AS sent,
         (SELECT name FROM users WHERE id = $1) AS my_name,
         (SELECT active_pet FROM users WHERE id = $1) AS my_pet,
         (SELECT name FROM users WHERE id = $2) AS their_name,
         -- Awake between wake and sleep time, also when sleep time is after midnight.
         (SELECT CASE WHEN w <= s THEN t BETWEEN w AND s ELSE t >= w OR t <= s END
            FROM (SELECT (now() AT TIME ZONE tz)::time AS t, COALESCE(wake_time, $3::time) AS w, COALESCE(sleep_time, $4::time) AS s
                  FROM users WHERE id = $2) x) AS awake`,
      [userId, friendId, DEFAULT_WAKE, DEFAULT_SLEEP],
    );
    const r = rows[0];
    const them = r.their_name ?? 'Your friend';
    if (r.last_pair) {
      const wait = new Date(r.last_pair).getTime() + NUDGE_LIMITS.perPairMinutes * 60_000 - Date.now();
      if (wait > 0) throw new TooSoon(`You nudged ${them} recently. Give them a little time.`, Math.ceil(wait / 1000));
    }
    if (r.sent >= NUDGE_LIMITS.sentPerDay) throw new TooSoon("That's a lot of nudges today. Try again tomorrow.", 3600);
    if (r.received >= NUDGE_LIMITS.receivedPerDay) throw new TooSoon(`${them} has had plenty of nudges today.`, 3600);
    if (!r.awake) throw new ConflictException(`${them} is asleep right now. Try in the morning!`);

    await this.db.query('INSERT INTO nudges (from_user, to_user) VALUES ($1, $2)', [userId, friendId]);
    const from = r.my_name ?? 'A friend';
    const delivered = await this.push.sendToUser(friendId, 'nudge', {
      title: `${from} nudged you`,
      body: NUDGE_LINES[randomInt(NUDGE_LINES.length)],
      data: { type: 'nudge', fromId: userId, fromName: from, fromPet: r.my_pet },
    });
    return { sent: true, delivered };
  }
}
