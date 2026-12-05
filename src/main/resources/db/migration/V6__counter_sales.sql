-- Counter sales: charged in one step with no table (e.g. registered from WhatsApp through the MCP).
-- kind says what a bill is instead of guessing from a null table_id.
ALTER TABLE table_session ADD COLUMN kind VARCHAR(10) NOT NULL DEFAULT 'TABLE'
    CHECK (kind IN ('TABLE', 'DELIVERY', 'COUNTER'));
UPDATE table_session SET kind = 'DELIVERY' WHERE table_id IS NULL;

-- Idempotency key sent by the client: a retried call returns the sale already recorded.
ALTER TABLE table_session ADD COLUMN client_ref VARCHAR(64);
CREATE UNIQUE INDEX uq_session_client_ref ON table_session (tenant_id, client_ref) WHERE client_ref IS NOT NULL;
CREATE INDEX idx_session_kind ON table_session (tenant_id, kind, closed_at);

ALTER TABLE order_ticket DROP CONSTRAINT order_ticket_source_check;
ALTER TABLE order_ticket ADD CONSTRAINT order_ticket_source_check
    CHECK (source IN ('WAITER', 'QR', 'DELIVERY', 'COUNTER'));
ALTER TABLE order_ticket DROP CONSTRAINT order_ticket_place_check;
ALTER TABLE order_ticket ADD CONSTRAINT order_ticket_place_check
    CHECK (table_id IS NOT NULL OR delivery_id IS NOT NULL OR source = 'COUNTER');
