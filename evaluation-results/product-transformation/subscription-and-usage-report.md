# VELQON — Subscription, Daily Usage Quota & Billing Report

- **Date**: 2026-12-15
- **Files**: `UserDocument.java`, `QuotaAndSubscriptionService.java`, `QuotaExceededException.java`, `SubscriptionController.java`, `PipelineController.java`, `SecurityConfig.java`, `SubscriptionPanel.jsx`

## 1. Daily Quota & Reset Architecture
- **Reused MongoDB Collection (`users`)**: Extended `UserDocument` with `planTier` (`FREE`), `billingCycle` (`NONE`), `subscriptionStatus` (`ACTIVE`), `subscriptionExpiresAt`, `dailyExecutionsUsed`, `usageDateIst`, and `usageHistory` (last 30 entries).
- **Atomic Enforcement**: `QuotaAndSubscriptionService.consumeExecutionCredit` uses `MongoTemplate.findAndModify` with atomic `dailyExecutionsUsed < limit` criteria and `$inc` (+ `synchronized` fallback in pure unit tests).
- **Credit Policy**: Top-level task executions (`run-multi`, `run-async`, `analyze`, `generate`, `chat`) consume **1** execution credit; internal agent steps, debug retries, and SSE streaming do **not** consume extra credits.
- **Daily Reset (`Asia/Kolkata`)**: Resets at `00:00 IST` (`Resets at 12:00 AM IST`). Expired paid subscriptions automatically downgrade to `FREE`.
- **Exhausted State**: Throws `QuotaExceededException` -> HTTP `402 Payment Required` (`code: "DAILY_QUOTA_EXCEEDED"`), triggering the frontend `"Daily free usage completed."` upgrade screen.

## 2. Billing & Webhook Security
- `POST /api/subscription/checkout` returns `503 Service Unavailable` when `BILLING_PROVIDER` / `BILLING_SECRET_KEY` are not configured (never simulates fake payment success).
- `POST /api/subscription/webhook` enforces HMAC-SHA256 signature verification (`X-Webhook-Signature` vs `BILLING_WEBHOOK_SECRET`), returning `401` on missing/invalid signatures.

## 3. Verification
- `QuotaAndSubscriptionServiceTest` (`2/2` quota/webhook tests): verified 5/day limit, `QuotaExceededException` on 6th, midnight IST rollover reset, expired `PRO` downgrade, and HMAC webhook verification.
- Live `GET /api/subscription/status`: `{"planTier":"FREE","dailyUsed":0,"dailyLimit":5,"remaining":5,"resetDisplay":"Resets at 12:00 AM IST","paymentGatewayConfigured":false}`.
- Live `POST /api/subscription/checkout`: returned `503`.
