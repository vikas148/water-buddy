package com.waterbuddy.core.data.sync

// TODO: @HiltWorker CoroutineWorker that batches unsynced rows to POST /v1/logs:batch
// with exponential backoff and a random 0-5 min initial delay (morning-rush protection).
class SyncWorker
