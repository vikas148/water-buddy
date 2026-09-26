/** BullMQ queue names. At scale these become separate Pub/Sub topics with their own worker pools. */
export const Queues = {
  push: 'push',          // nudges, social notifications, campaign batches
  billing: 'billing',    // Play RTDN events
  streaks: 'streaks',    // per-timezone day close
  maintenance: 'maintenance', // weekly leaderboard snapshot, stale device cleanup
} as const;
