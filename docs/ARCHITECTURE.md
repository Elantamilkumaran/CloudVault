# CloudVault Architecture & Cost-Protection Specification

## 1. Layered Backend Design

1. **Security & Rate-Limiting Filters (`com.cloudvault.security`)**
   - `AuthRateLimitFilter` throttles `/api/auth/**` requests per IP.
   - `JwtAuthenticationFilter` validates HMAC-SHA256 JWTs and populates `AuthenticatedUser`.
   - `AesGcmEncryptionService` encrypts/decrypts provider credentials using a 256-bit master key and unique 12-byte random IVs.
2. **REST Controllers** (`auth`, `connection`, `file`, `folder`, `transfer`, `usage`)
   - Validate all DTOs via Jakarta Validation and scope every query by `SecurityContextHelper.requireCurrentUser().userId()`.
3. **Cost-Protection Core (`com.cloudvault.cost`)**
   - `GuardedStorageExecutor` is the sole gateway to `StorageProvider` implementations.
   - `CostProtectionService` enforces default-deny reservations using PostgreSQL `PESSIMISTIC_WRITE` row locks on `usage_budgets`, idempotency keys in `budget_reservations`, and independent `REQUIRES_NEW` audit logging in `UsageAuditService`.
   - `CountingLimitInputStream` enforces actual streamed bytes server-side, never trusting frontend-supplied sizes.
   - `ReservationReaperJob` expires timed-out reservations every 30 seconds.
4. **Storage Provider Adapters (`com.cloudvault.storage.provider`)**
   - `StorageProvider` interface implemented by `BackblazeB2StorageProvider` and `TigrisStorageProvider` via `AbstractS3CompatibleStorageProvider` (AWS SDK for Java v2 with `RetryPolicy.none()` so retries are never un-metered).

## 2. Database Schema (`V1__init_schema.sql`)

- `users`, `refresh_tokens`, `user_settings`
- `storage_connections` (encrypted credentials, protection mode, inventory timestamps)
- `folders`, `files`, `file_transfers`
- `usage_budgets`, `budget_reservations`, `usage_events`
- `paid_entitlements`, `payment_verification_audit`

## 3. Safe Allowance Formula

```text
EffectiveRecordedUsage = MAX(recorded_usage, COALESCE(provider_reported_usage, recorded_usage))
RemainingSafeAllowance = verified_limit - EffectiveRecordedUsage - reserved_usage - safety_reserve
```

Any operation requesting `amount > RemainingSafeAllowance`, or encountering `UNVERIFIED`, `UNKNOWN`, `STALE`, `RESTRICTED`, or `BLOCKED` status, is rejected before contacting the cloud provider.
