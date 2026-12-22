-- Enable logical WAL CDC replication publication for Debezium Outbox EventRouter.
-- Safe to run regardless of whether ledger-service operates in polling or cdc mode.
ALTER TABLE outbox_events REPLICA IDENTITY DEFAULT;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'nexuspay_outbox_pub') THEN
        CREATE PUBLICATION nexuspay_outbox_pub FOR TABLE outbox_events;
    END IF;
END
$$;
