-- CloudVault V1 Initial Schema
-- Strict Cost Protection, Multi-Cloud BYOS Connections, Auth, Files, Transfers, Entitlements

CREATE TABLE users (
    id UUID PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    email VARCHAR(255) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(32) NOT NULL DEFAULT 'USER',
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_users_email ON users (email);

CREATE TABLE refresh_tokens (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    token_hash VARCHAR(128) NOT NULL UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_refresh_tokens_user ON refresh_tokens (user_id);

CREATE TABLE user_settings (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL UNIQUE REFERENCES users (id) ON DELETE CASCADE,
    theme VARCHAR(32) NOT NULL DEFAULT 'dark',
    default_storage_provider VARCHAR(32),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE storage_connections (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    provider VARCHAR(32) NOT NULL,
    connection_name VARCHAR(120) NOT NULL,
    bucket_name VARCHAR(255) NOT NULL,
    endpoint VARCHAR(512) NOT NULL,
    region VARCHAR(64) NOT NULL,
    encrypted_credentials TEXT NOT NULL,
    connection_status VARCHAR(32) NOT NULL DEFAULT 'PENDING_VERIFICATION',
    cost_protection_mode VARCHAR(32) NOT NULL DEFAULT 'RESTRICTED',
    dedicated_bucket_confirmed BOOLEAN NOT NULL DEFAULT FALSE,
    last_inventory_at TIMESTAMPTZ,
    last_reconciled_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_user_connection_name UNIQUE (user_id, connection_name)
);

CREATE INDEX idx_storage_connections_user ON storage_connections (user_id);

CREATE TABLE folders (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    storage_connection_id UUID NOT NULL REFERENCES storage_connections (id) ON DELETE CASCADE,
    parent_folder_id UUID REFERENCES folders (id) ON DELETE CASCADE,
    folder_name VARCHAR(255) NOT NULL,
    prefix_path VARCHAR(1024) NOT NULL,
    is_trashed BOOLEAN NOT NULL DEFAULT FALSE,
    trashed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_folders_user_conn_parent ON folders (user_id, storage_connection_id, parent_folder_id);

CREATE TABLE files (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    storage_connection_id UUID NOT NULL REFERENCES storage_connections (id) ON DELETE CASCADE,
    folder_id UUID REFERENCES folders (id) ON DELETE SET NULL,
    object_key VARCHAR(1024) NOT NULL,
    file_name VARCHAR(255) NOT NULL,
    content_type VARCHAR(255) NOT NULL,
    file_size BIGINT NOT NULL CHECK (file_size >= 0),
    checksum VARCHAR(128),
    is_starred BOOLEAN NOT NULL DEFAULT FALSE,
    is_trashed BOOLEAN NOT NULL DEFAULT FALSE,
    trashed_at TIMESTAMPTZ,
    last_modified TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_conn_object_key UNIQUE (storage_connection_id, object_key)
);

CREATE INDEX idx_files_user_conn_folder ON files (user_id, storage_connection_id, folder_id);
CREATE INDEX idx_files_user_recent ON files (user_id, is_trashed, last_modified DESC);

CREATE TABLE file_transfers (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    source_connection_id UUID NOT NULL REFERENCES storage_connections (id) ON DELETE CASCADE,
    destination_connection_id UUID NOT NULL REFERENCES storage_connections (id) ON DELETE CASCADE,
    source_file_id UUID REFERENCES files (id) ON DELETE SET NULL,
    source_object_key VARCHAR(1024) NOT NULL,
    destination_object_key VARCHAR(1024) NOT NULL,
    transfer_type VARCHAR(16) NOT NULL,
    status VARCHAR(32) NOT NULL,
    total_bytes BIGINT NOT NULL DEFAULT 0 CHECK (total_bytes >= 0),
    transferred_bytes BIGINT NOT NULL DEFAULT 0 CHECK (transferred_bytes >= 0),
    error_message VARCHAR(1024),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_transfers_user_created ON file_transfers (user_id, created_at DESC);

CREATE TABLE usage_budgets (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    storage_connection_id UUID NOT NULL REFERENCES storage_connections (id) ON DELETE CASCADE,
    resource_type VARCHAR(32) NOT NULL,
    request_class VARCHAR(64) NOT NULL,
    verified_limit BIGINT NOT NULL CHECK (verified_limit >= 0),
    recorded_usage BIGINT NOT NULL DEFAULT 0 CHECK (recorded_usage >= 0),
    provider_reported_usage BIGINT CHECK (provider_reported_usage >= 0),
    reserved_usage BIGINT NOT NULL DEFAULT 0 CHECK (reserved_usage >= 0),
    safety_reserve BIGINT NOT NULL DEFAULT 0 CHECK (safety_reserve >= 0),
    remaining_safe_allowance BIGINT NOT NULL DEFAULT 0,
    verification_status VARCHAR(32) NOT NULL DEFAULT 'UNVERIFIED',
    allowance_source VARCHAR(255) NOT NULL,
    verification_notes VARCHAR(1024),
    effective_date TIMESTAMPTZ NOT NULL,
    last_verified_at TIMESTAMPTZ,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_budget_conn_resource_class UNIQUE (storage_connection_id, resource_type, request_class)
);

CREATE INDEX idx_usage_budgets_user_conn ON usage_budgets (user_id, storage_connection_id);

CREATE TABLE budget_reservations (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    storage_connection_id UUID NOT NULL REFERENCES storage_connections (id) ON DELETE CASCADE,
    operation_id VARCHAR(128) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    resource_type VARCHAR(32) NOT NULL,
    request_class VARCHAR(64) NOT NULL,
    reserved_amount BIGINT NOT NULL CHECK (reserved_amount >= 0),
    actual_amount BIGINT CHECK (actual_amount >= 0),
    reservation_status VARCHAR(32) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_reservation_op_res_cls UNIQUE (operation_id, resource_type, request_class),
    CONSTRAINT uq_reservation_idem_res_cls UNIQUE (idempotency_key, resource_type, request_class)
);

CREATE INDEX idx_reservations_status_exp ON budget_reservations (reservation_status, expires_at);
CREATE INDEX idx_reservations_conn ON budget_reservations (storage_connection_id);

CREATE TABLE usage_events (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    storage_connection_id UUID NOT NULL REFERENCES storage_connections (id) ON DELETE CASCADE,
    operation_type VARCHAR(64) NOT NULL,
    resource_type VARCHAR(32) NOT NULL,
    request_class VARCHAR(64) NOT NULL,
    quantity BIGINT NOT NULL CHECK (quantity >= 0),
    operation_id VARCHAR(128) NOT NULL,
    status VARCHAR(32) NOT NULL,
    block_reason VARCHAR(1024),
    timestamp TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_usage_events_user_conn_ts ON usage_events (user_id, storage_connection_id, timestamp DESC);

CREATE TABLE payment_verification_audit (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    payment_reference VARCHAR(255) NOT NULL UNIQUE,
    verification_status VARCHAR(32) NOT NULL,
    verification_source VARCHAR(128) NOT NULL,
    raw_payload_hash VARCHAR(128) NOT NULL,
    verified_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE paid_entitlements (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    storage_connection_id UUID NOT NULL REFERENCES storage_connections (id) ON DELETE CASCADE,
    entitlement_type VARCHAR(64) NOT NULL,
    entitlement_value BIGINT NOT NULL CHECK (entitlement_value >= 0),
    verification_status VARCHAR(32) NOT NULL,
    payment_audit_id UUID REFERENCES payment_verification_audit (id) ON DELETE RESTRICT,
    effective_at TIMESTAMPTZ,
    expires_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_paid_entitlements_user_conn ON paid_entitlements (user_id, storage_connection_id);
