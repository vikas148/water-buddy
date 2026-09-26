package com.waterbuddy.feature.billing

/**
 * v1.2: Play Billing wrapper. Prices come from queryProductDetails (never hard-coded).
 * Purchase token goes to POST /v1/billing/verify; the server is the source of truth for premium.
 */
class BillingRepository
