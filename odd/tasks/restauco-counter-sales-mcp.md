# restauco-counter-sales-mcp
Objective: let restaurant members register counter sales through the per-tenant MCP (consumed by Hermes Agent over WhatsApp), with product lookup tools so no sale references a non-existent product.
Branch: feat/mcp-counter-sales · Delivery: ask-on-risk · Runner: `./gradlew test` (JUnit 5 + Mockito)

## Specs
- S1: "quiero añadir un mcp para restauco por tenant que le permita al cliente poder registrar via whatsapp pedidos o registrar las ventas directametnes para bajar la friccion al momento de llevar la contabilidad" — channel is Hermes Agent ("la idea es un mcp para poder integrarlo con hermes agent"); restauco only exposes MCP tools.
- S2: A "venta directa" is a counter sale (user chose "Venta de mostrador"): one tool call charges menu items with no table, records payments, skips the kitchen, and counts in the sales report.
- S3: "ademas tiene que tener tools para saber que productos se venden de manera de no rgistrarr ventas de cosas que no existen" — `list_products` and `find_products` tools; `record_counter_sale` rejects unknown/inactive/unavailable products server-side and persists nothing.
- S4: Idempotency: a repeated `clientRef` returns the existing sale instead of a duplicate.
- S5: Owners can cancel a counter sale (drops it from reports); members can list recent counter sales.
- S6: Existing table and delivery flows keep their behavior (deliveries stay DELIVERY after the migration).
- S7: README documents the Hermes Agent config.

## Tasks
- T1 [S2,S4,S6] migration V6 + domain (SessionKind, clientRef, TicketSource.COUNTER) + mappers — inline — done bbce23c (TableSessionTest; V6 applied on throwaway Postgres 16, backfill TABLE/DELIVERY verified)
- T2 [S2,S3,S4,S5] use cases RecordCounterSale / CancelCounterSale / ListCounterSales / FindProducts + tests — inline — done f13970f (RED: compile failure; GREEN: 18 new tests)
- T3 [S3,S5] MCP tools + hints + SalesToolsTest — inline — done fce51c2 (9 tests)
- T4 [S7] docs (docs/hermes-agent.md; README left untouched because it has uncommitted user edits) — inline — done

## Log
- L1 (2026-12-05) user: "quiero añadir un mcp para restauco por tenant que le permita al cliente poder registrar via whatsapp pedidos o registrar las ventas directametnes para bajar la friccion al momento de llevar la contabilidad"
- L2 (2026-12-05) user: "la idea es un mcp para poder integrarlo con hermes agent"; chose "Venta de mostrador".
- L3 (2026-12-05) user: "ademas tiene que tener tools para saber que productos se venden de manera de no rgistrarr ventas de cosas que no existen"
- L4 Finding: existing McpTool hints (readOnly/idempotent/non-destructive) are correct for current tools (availability toggles are idempotent); only new tools need destructive/non-idempotent hints.
- L5 Finding: `TableSession.isDelivery()` has no callers; deliveries are listed via `delivery_order`, open bills via `table_id IS NOT NULL`.
- L6 Verification: `./gradlew test` in amazoncorretto:25 container → tests=108 failures=0 errors=0. V1–V6 applied to postgres:16-alpine; counter ticket without table accepted, duplicate client_ref rejected, invalid kind rejected, waiter ticket still accepted.
- L7 Not verified: app boot with Hibernate `ddl-auto: validate` against V6; live Hermes Agent + WhatsApp round trip.
- L8 Independent verifier (sonnet): S1–S7 PASS, no blockers. Follow-up c886a2a: kitchen stats exclude COUNTER tickets; concurrent clientRef race returns a tool error; cancel description explains new clientRef.
- L9 Native RDD review (lineage review-d4faaf5d59944ac2, lenses risk/resilience/reliability, consent granted) over 33c9224..c886a2a: approved, acknowledged, authority burned. Advisory findings fixed in 8115db2 (R3-001 wordless query matched whole menu; R3-002/R4-001 CONFLICT only for uq_session_client_ref; R3-003 ListCounterSalesUseCaseTest). R4-002 (replayed clientRef with a different payload is not compared) left as documented behavior.
- L10 8115db2 assessed: medium, review_due=false (under_budget), pending boundary. Suite: tests=112 failures=0 errors=0.
