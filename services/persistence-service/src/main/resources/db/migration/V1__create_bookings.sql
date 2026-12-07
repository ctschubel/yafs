CREATE TYPE booking_identity AS (
    user_id        text,
    account_iban   text,
    transaction_id text
);

CREATE TABLE bookings (
    user_id                        text        NOT NULL,
    account_iban                   text        NOT NULL,
    transaction_id                 text        NOT NULL,
    booking_date                   date        NOT NULL,
    amount                         numeric     NOT NULL,
    currency                       text        NOT NULL,
    counterparty_name              text,
    purpose                        text,
    merchant_normalized            text        NOT NULL,
    category                       text        NOT NULL,
    is_recurring                   boolean     NOT NULL,
    classification_config_version text,
    classification_rule_id        text,
    stored_at                      timestamptz NOT NULL,
    -- Hash indexes can index long identifiers. The exclusion operator checks full tuple equality.
    CONSTRAINT bookings_identity EXCLUDE USING hash (
        (ROW(user_id, account_iban, transaction_id)::booking_identity) WITH =
    )
);

CREATE INDEX bookings_by_user ON bookings USING hash (user_id);
