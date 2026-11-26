CREATE TABLE IF NOT EXISTS wallets (
    id UUID PRIMARY KEY,
    wallet_number VARCHAR(64) NOT NULL UNIQUE,
    status VARCHAR(16) NOT NULL
        CHECK (status IN ('PENDING', 'ACTIVE', 'BLOCKED', 'CLOSED')),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    version BIGINT NOT NULL DEFAULT 0
)@@

CREATE TABLE IF NOT EXISTS wallet_identities (
    wallet_id UUID PRIMARY KEY REFERENCES wallets (id),
    document_type VARCHAR(16) NOT NULL
        CHECK (document_type IN ('DNI', 'CEX', 'PASSPORT')),
    document_ciphertext TEXT NOT NULL,
    document_lookup_hmac CHAR(64) NOT NULL,
    key_version VARCHAR(32) NOT NULL,
    verified_at TIMESTAMPTZ,
    released_at TIMESTAMPTZ
)@@

ALTER TABLE wallet_identities
    ADD COLUMN IF NOT EXISTS released_at TIMESTAMPTZ@@

CREATE UNIQUE INDEX IF NOT EXISTS idx_wallet_identities_active_document
    ON wallet_identities (document_type, document_lookup_hmac)
    WHERE released_at IS NULL@@

CREATE TABLE IF NOT EXISTS wallet_contact_points (
    id UUID PRIMARY KEY,
    wallet_id UUID NOT NULL REFERENCES wallets (id),
    contact_type VARCHAR(8) NOT NULL
        CHECK (contact_type IN ('PHONE', 'EMAIL')),
    value_ciphertext TEXT NOT NULL,
    lookup_hmac CHAR(64) NOT NULL,
    key_version VARCHAR(32) NOT NULL,
    is_primary BOOLEAN NOT NULL DEFAULT FALSE,
    verified_at TIMESTAMPTZ,
    valid_from TIMESTAMPTZ NOT NULL,
    valid_to TIMESTAMPTZ
)@@

CREATE INDEX IF NOT EXISTS idx_wallet_contacts_lookup
    ON wallet_contact_points (contact_type, lookup_hmac)@@

CREATE INDEX IF NOT EXISTS idx_wallet_contacts_current
    ON wallet_contact_points (wallet_id, contact_type)
    WHERE valid_to IS NULL@@

CREATE UNIQUE INDEX IF NOT EXISTS idx_wallet_contacts_active_phone
    ON wallet_contact_points (lookup_hmac)
    WHERE contact_type = 'PHONE' AND valid_to IS NULL@@

CREATE TABLE IF NOT EXISTS wallet_devices (
    id UUID PRIMARY KEY,
    wallet_id UUID NOT NULL REFERENCES wallets (id),
    imei_ciphertext TEXT NOT NULL,
    imei_lookup_hmac CHAR(64) NOT NULL,
    key_version VARCHAR(32) NOT NULL,
    status VARCHAR(16) NOT NULL
        CHECK (status IN ('ACTIVE', 'RETIRED')),
    registered_at TIMESTAMPTZ NOT NULL,
    retired_at TIMESTAMPTZ
)@@

CREATE INDEX IF NOT EXISTS idx_wallet_devices_lookup
    ON wallet_devices (imei_lookup_hmac)@@

CREATE UNIQUE INDEX IF NOT EXISTS idx_wallet_devices_active_imei
    ON wallet_devices (imei_lookup_hmac)
    WHERE status = 'ACTIVE'@@
CREATE TABLE IF NOT EXISTS wallet_card_links (
    id UUID PRIMARY KEY,
    wallet_id UUID NOT NULL REFERENCES wallets (id),
    card_reference VARCHAR(128) NOT NULL,
    status VARCHAR(16) NOT NULL
        CHECK (status IN ('PENDING', 'ACTIVE', 'REJECTED', 'UNLINKED', 'INVALID')),
    requested_at TIMESTAMPTZ NOT NULL,
    confirmed_at TIMESTAMPTZ,
    unlinked_at TIMESTAMPTZ,
    correlation_id VARCHAR(128) NOT NULL
)@@

CREATE INDEX IF NOT EXISTS idx_wallet_card_links_wallet
    ON wallet_card_links (wallet_id, status)@@

CREATE TABLE IF NOT EXISTS wallet_account_links (
    id UUID PRIMARY KEY,
    wallet_id UUID NOT NULL REFERENCES wallets (id),
    card_link_id UUID NOT NULL REFERENCES wallet_card_links (id),
    account_reference VARCHAR(128) NOT NULL,
    status VARCHAR(16) NOT NULL
        CHECK (status IN ('ACTIVE', 'ENDED', 'INVALID')),
    confirmed_at TIMESTAMPTZ NOT NULL,
    ended_at TIMESTAMPTZ,
    last_balance_event_at TIMESTAMPTZ
)@@

CREATE INDEX IF NOT EXISTS idx_wallet_account_links_wallet
    ON wallet_account_links (wallet_id, status)@@

CREATE TABLE IF NOT EXISTS wallet_balance_projection (
    wallet_account_link_id UUID NOT NULL REFERENCES wallet_account_links (id),
    currency CHAR(3) NOT NULL CHECK (currency = 'PEN'),
    ledger_balance NUMERIC(19, 2) NOT NULL,
    available_balance NUMERIC(19, 2) NOT NULL,
    as_of TIMESTAMPTZ NOT NULL,
    source_event_id UUID NOT NULL,
    version BIGINT NOT NULL,
    PRIMARY KEY (wallet_account_link_id, currency)
)@@

CREATE TABLE IF NOT EXISTS wallet_payments (
    id UUID PRIMARY KEY,
    payment_reference VARCHAR(64) NOT NULL UNIQUE,
    source_wallet_id UUID NOT NULL REFERENCES wallets (id),
    target_wallet_id UUID NOT NULL REFERENCES wallets (id),
    amount NUMERIC(19, 2) NOT NULL CHECK (amount > 0),
    currency CHAR(3) NOT NULL CHECK (currency = 'PEN'),
    status VARCHAR(32) NOT NULL
        CHECK (status IN (
            'REQUESTED',
            'VALIDATING_LINKS',
            'DEBIT_REQUESTED',
            'DEBIT_CONFIRMED',
            'CREDIT_REQUESTED',
            'COMPLETED',
            'REJECTED',
            'COMPENSATION_REQUESTED',
            'COMPENSATED'
        )),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    completed_at TIMESTAMPTZ,
    failure_code VARCHAR(64),
    correlation_id VARCHAR(128) NOT NULL,
    CHECK (source_wallet_id <> target_wallet_id)
)@@

CREATE INDEX IF NOT EXISTS idx_wallet_payments_source_date
    ON wallet_payments (source_wallet_id, created_at DESC)@@

CREATE INDEX IF NOT EXISTS idx_wallet_payments_target_date
    ON wallet_payments (target_wallet_id, created_at DESC)@@

CREATE INDEX IF NOT EXISTS idx_wallet_payments_status_date
    ON wallet_payments (status, created_at)@@

CREATE TABLE IF NOT EXISTS payment_operations (
    id UUID PRIMARY KEY,
    payment_id UUID NOT NULL REFERENCES wallet_payments (id),
    operation_type VARCHAR(16) NOT NULL
        CHECK (operation_type IN ('DEBIT', 'CREDIT', 'COMPENSATION')),
    status VARCHAR(16) NOT NULL
        CHECK (status IN ('REQUESTED', 'CONFIRMED', 'REJECTED', 'FAILED')),
    external_reference VARCHAR(128),
    request_event_id UUID NOT NULL,
    result_event_id UUID,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
)@@

CREATE INDEX IF NOT EXISTS idx_payment_operations_payment
    ON payment_operations (payment_id, operation_type)@@

CREATE TABLE IF NOT EXISTS payment_status_history (
    id UUID PRIMARY KEY,
    payment_id UUID NOT NULL REFERENCES wallet_payments (id),
    from_status VARCHAR(32),
    to_status VARCHAR(32) NOT NULL,
    reason_code VARCHAR(64),
    event_id UUID,
    created_at TIMESTAMPTZ NOT NULL
)@@

CREATE INDEX IF NOT EXISTS idx_payment_status_history_payment_date
    ON payment_status_history (payment_id, created_at)@@

CREATE TABLE IF NOT EXISTS wallet_status_history (
    id UUID PRIMARY KEY,
    wallet_id UUID NOT NULL REFERENCES wallets (id),
    from_status VARCHAR(16),
    to_status VARCHAR(16) NOT NULL
        CHECK (to_status IN ('PENDING', 'ACTIVE', 'BLOCKED', 'CLOSED')),
    reason_code VARCHAR(64),
    changed_by VARCHAR(128),
    correlation_id VARCHAR(128) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
)@@

CREATE INDEX IF NOT EXISTS idx_wallet_status_history_wallet_date
    ON wallet_status_history (wallet_id, created_at)@@

CREATE TABLE IF NOT EXISTS idempotency_records (
    scope VARCHAR(64) NOT NULL,
    key_hmac CHAR(64) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    resource_type VARCHAR(32) NOT NULL,
    resource_id UUID NOT NULL,
    response_status INTEGER,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ,
    PRIMARY KEY (scope, key_hmac)
)@@

CREATE TABLE IF NOT EXISTS outbox_events (
    event_id UUID PRIMARY KEY,
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_id UUID NOT NULL,
    event_type VARCHAR(128) NOT NULL,
    event_version INTEGER NOT NULL,
    payload JSONB NOT NULL,
    correlation_id VARCHAR(128) NOT NULL,
    causation_id VARCHAR(128),
    occurred_at TIMESTAMPTZ NOT NULL,
    published_at TIMESTAMPTZ,
    attempts INTEGER NOT NULL DEFAULT 0
)@@

CREATE INDEX IF NOT EXISTS idx_outbox_events_pending
    ON outbox_events (occurred_at)
    WHERE published_at IS NULL@@

CREATE TABLE IF NOT EXISTS inbox_events (
    consumer_name VARCHAR(128) NOT NULL,
    event_id UUID NOT NULL,
    status VARCHAR(16) NOT NULL
        CHECK (status IN ('RECEIVED', 'PROCESSED', 'FAILED')),
    received_at TIMESTAMPTZ NOT NULL,
    processed_at TIMESTAMPTZ,
    error_code VARCHAR(64),
    PRIMARY KEY (consumer_name, event_id)
)@@

CREATE TABLE IF NOT EXISTS wallet_ledger_accounts (
    id UUID PRIMARY KEY,
    wallet_id UUID REFERENCES wallets (id),
    account_code VARCHAR(64) NOT NULL UNIQUE,
    account_type VARCHAR(32) NOT NULL
        CHECK (account_type IN (
            'WALLET_LIABILITY',
            'BANK_SETTLEMENT_ASSET',
            'SUSPENSE_ASSET',
            'FEE_REVENUE'
        )),
    normal_side VARCHAR(6) NOT NULL
        CHECK (normal_side IN ('DEBIT', 'CREDIT')),
    currency CHAR(3) NOT NULL CHECK (currency = 'PEN'),
    status VARCHAR(16) NOT NULL
        CHECK (status IN ('ACTIVE', 'CLOSED')),
    created_at TIMESTAMPTZ NOT NULL,
    UNIQUE (id, currency),
    UNIQUE (wallet_id, account_type, currency),
    CHECK (
        (account_type = 'WALLET_LIABILITY' AND wallet_id IS NOT NULL
            AND normal_side = 'CREDIT')
        OR
        (account_type IN ('BANK_SETTLEMENT_ASSET', 'SUSPENSE_ASSET')
            AND wallet_id IS NULL AND normal_side = 'DEBIT')
        OR
        (account_type = 'FEE_REVENUE' AND wallet_id IS NULL
            AND normal_side = 'CREDIT')
    )
)@@

CREATE TABLE IF NOT EXISTS wallet_ledger_transactions (
    id UUID PRIMARY KEY,
    transaction_reference VARCHAR(64) NOT NULL UNIQUE,
    transaction_type VARCHAR(32) NOT NULL
        CHECK (transaction_type IN (
            'WALLET_TRANSFER',
            'BANK_FUNDING',
            'BANK_WITHDRAWAL',
            'REVERSAL',
            'ADJUSTMENT'
        )),
    status VARCHAR(8) NOT NULL
        CHECK (status IN ('DRAFT', 'POSTED')),
    currency CHAR(3) NOT NULL CHECK (currency = 'PEN'),
    wallet_payment_id UUID REFERENCES wallet_payments (id),
    idempotency_scope VARCHAR(64) NOT NULL,
    idempotency_key_hmac CHAR(64) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    correlation_id VARCHAR(128) NOT NULL,
    external_reference VARCHAR(128),
    reversal_of_id UUID REFERENCES wallet_ledger_transactions (id),
    created_at TIMESTAMPTZ NOT NULL,
    posted_at TIMESTAMPTZ,
    UNIQUE (id, currency),
    UNIQUE (idempotency_scope, idempotency_key_hmac),
    CHECK ((status = 'POSTED') = (posted_at IS NOT NULL)),
    CHECK (reversal_of_id IS NULL OR reversal_of_id <> id)
)@@

CREATE INDEX IF NOT EXISTS idx_wallet_ledger_transactions_wallet_payment
    ON wallet_ledger_transactions (wallet_payment_id)
    WHERE wallet_payment_id IS NOT NULL@@

CREATE INDEX IF NOT EXISTS idx_wallet_ledger_transactions_reversal
    ON wallet_ledger_transactions (reversal_of_id)
    WHERE reversal_of_id IS NOT NULL@@

CREATE TABLE IF NOT EXISTS wallet_ledger_entries (
    id UUID PRIMARY KEY,
    transaction_id UUID NOT NULL,
    ledger_account_id UUID NOT NULL,
    entry_number INTEGER NOT NULL CHECK (entry_number > 0),
    entry_side VARCHAR(6) NOT NULL
        CHECK (entry_side IN ('DEBIT', 'CREDIT')),
    amount NUMERIC(19, 2) NOT NULL CHECK (amount > 0),
    currency CHAR(3) NOT NULL CHECK (currency = 'PEN'),
    created_at TIMESTAMPTZ NOT NULL,
    FOREIGN KEY (transaction_id, currency)
        REFERENCES wallet_ledger_transactions (id, currency),
    FOREIGN KEY (ledger_account_id, currency)
        REFERENCES wallet_ledger_accounts (id, currency),
    UNIQUE (transaction_id, entry_number)
)@@

CREATE INDEX IF NOT EXISTS idx_wallet_ledger_entries_account_date
    ON wallet_ledger_entries (ledger_account_id, created_at)@@

CREATE TABLE IF NOT EXISTS wallet_balance_projection_internal (
    wallet_id UUID NOT NULL REFERENCES wallets (id),
    currency CHAR(3) NOT NULL CHECK (currency = 'PEN'),
    available_amount NUMERIC(19, 2) NOT NULL CHECK (available_amount >= 0),
    reserved_amount NUMERIC(19, 2) NOT NULL CHECK (reserved_amount >= 0),
    version BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (wallet_id, currency)
)@@

CREATE TABLE IF NOT EXISTS wallet_fund_holds (
    id UUID PRIMARY KEY,
    wallet_id UUID NOT NULL REFERENCES wallets (id),
    payment_id UUID NOT NULL REFERENCES wallet_payments (id),
    amount NUMERIC(19, 2) NOT NULL CHECK (amount > 0),
    currency CHAR(3) NOT NULL CHECK (currency = 'PEN'),
    status VARCHAR(16) NOT NULL
        CHECK (status IN ('ACTIVE', 'CAPTURED', 'RELEASED', 'EXPIRED')),
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    completed_at TIMESTAMPTZ,
    UNIQUE (payment_id),
    CHECK (expires_at > created_at),
    CHECK (
        (status = 'ACTIVE' AND completed_at IS NULL)
        OR (status <> 'ACTIVE' AND completed_at IS NOT NULL)
    )
)@@

CREATE INDEX IF NOT EXISTS idx_wallet_fund_holds_active
    ON wallet_fund_holds (wallet_id, expires_at)
    WHERE status = 'ACTIVE'@@

CREATE OR REPLACE FUNCTION yanki_assert_posted_ledger_transaction_balanced()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $function$
DECLARE
    target_transaction_id UUID;
    target_status VARCHAR(8);
    entry_count BIGINT;
    debit_total NUMERIC(19, 2);
    credit_total NUMERIC(19, 2);
BEGIN
    IF TG_TABLE_NAME = 'wallet_ledger_transactions' THEN
        target_transaction_id := NEW.id;
    ELSIF TG_OP = 'DELETE' THEN
        target_transaction_id := OLD.transaction_id;
    ELSE
        target_transaction_id := NEW.transaction_id;
    END IF;

    SELECT status
    INTO target_status
    FROM wallet_ledger_transactions
    WHERE id = target_transaction_id;

    IF target_status = 'POSTED' THEN
        SELECT
            COUNT(*),
            COALESCE(SUM(amount) FILTER (WHERE entry_side = 'DEBIT'), 0),
            COALESCE(SUM(amount) FILTER (WHERE entry_side = 'CREDIT'), 0)
        INTO entry_count, debit_total, credit_total
        FROM wallet_ledger_entries
        WHERE transaction_id = target_transaction_id;

        IF entry_count < 2 OR debit_total <> credit_total THEN
            RAISE EXCEPTION
                'Posted Yanki ledger transaction % is not balanced',
                target_transaction_id
                USING ERRCODE = '23514';
        END IF;
    END IF;

    RETURN NULL;
END;
$function$@@

CREATE OR REPLACE FUNCTION yanki_prevent_posted_ledger_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $function$
DECLARE
    target_transaction_id UUID;
    target_status VARCHAR(8);
BEGIN
    IF TG_TABLE_NAME = 'wallet_ledger_transactions' THEN
        IF TG_OP <> 'INSERT' AND OLD.status = 'POSTED' THEN
            RAISE EXCEPTION 'Posted Yanki ledger transactions are immutable'
                USING ERRCODE = '23514';
        END IF;
        IF TG_OP = 'DELETE' THEN
            RETURN OLD;
        END IF;
        RETURN NEW;
    END IF;

    IF TG_OP <> 'INSERT' THEN
        SELECT status INTO target_status
        FROM wallet_ledger_transactions
        WHERE id = OLD.transaction_id;
        IF target_status = 'POSTED' THEN
            RAISE EXCEPTION 'Entries of posted Yanki ledger transactions are immutable'
                USING ERRCODE = '23514';
        END IF;
    END IF;

    IF TG_OP <> 'DELETE' THEN
        target_transaction_id := NEW.transaction_id;
        SELECT status INTO target_status
        FROM wallet_ledger_transactions
        WHERE id = target_transaction_id;
        IF target_status = 'POSTED' THEN
            RAISE EXCEPTION 'Entries cannot be added to posted Yanki ledger transactions'
                USING ERRCODE = '23514';
        END IF;
        RETURN NEW;
    END IF;

    RETURN OLD;
END;
$function$@@

CREATE OR REPLACE FUNCTION yanki_release_wallet_identifiers_on_close()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $function$
BEGIN
    IF OLD.status <> 'CLOSED' AND NEW.status = 'CLOSED' THEN
        UPDATE wallet_identities
        SET released_at = NEW.updated_at
        WHERE wallet_id = NEW.id AND released_at IS NULL;

        UPDATE wallet_contact_points
        SET valid_to = NEW.updated_at
        WHERE wallet_id = NEW.id AND valid_to IS NULL;

        UPDATE wallet_devices
        SET status = 'RETIRED', retired_at = NEW.updated_at
        WHERE wallet_id = NEW.id AND status = 'ACTIVE';
    END IF;
    RETURN NEW;
END;
$function$@@

DROP TRIGGER IF EXISTS trg_yanki_ledger_transaction_immutable
    ON wallet_ledger_transactions@@
CREATE TRIGGER trg_yanki_ledger_transaction_immutable
    BEFORE UPDATE OR DELETE ON wallet_ledger_transactions
    FOR EACH ROW EXECUTE FUNCTION yanki_prevent_posted_ledger_mutation()@@

DROP TRIGGER IF EXISTS trg_yanki_ledger_entries_immutable
    ON wallet_ledger_entries@@
CREATE TRIGGER trg_yanki_ledger_entries_immutable
    BEFORE INSERT OR UPDATE OR DELETE ON wallet_ledger_entries
    FOR EACH ROW EXECUTE FUNCTION yanki_prevent_posted_ledger_mutation()@@

DROP TRIGGER IF EXISTS trg_yanki_ledger_transaction_balance
    ON wallet_ledger_transactions@@
CREATE CONSTRAINT TRIGGER trg_yanki_ledger_transaction_balance
    AFTER INSERT OR UPDATE ON wallet_ledger_transactions
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION yanki_assert_posted_ledger_transaction_balanced()@@

DROP TRIGGER IF EXISTS trg_yanki_ledger_entries_balance
    ON wallet_ledger_entries@@
CREATE CONSTRAINT TRIGGER trg_yanki_ledger_entries_balance
    AFTER INSERT OR UPDATE OR DELETE ON wallet_ledger_entries
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION yanki_assert_posted_ledger_transaction_balanced()@@

DROP TRIGGER IF EXISTS trg_yanki_release_wallet_identifiers_on_close
    ON wallets@@
CREATE TRIGGER trg_yanki_release_wallet_identifiers_on_close
    AFTER UPDATE OF status ON wallets
    FOR EACH ROW EXECUTE FUNCTION yanki_release_wallet_identifiers_on_close()@@
