# Recording sales from WhatsApp with Hermes Agent

Restaurant staff can report sales in a WhatsApp chat ("vendí 2 empanadas de carne y una Coca-Cola, en efectivo"). [Hermes Agent](https://hermes-agent.nousresearch.com) receives the message through its WhatsApp gateway and records the sale with the restaurant's MCP server. restauco runs no bot and no LLM: it only exposes tools and checks everything that is sent to them.

```mermaid
flowchart LR
    WA([WhatsApp]) --> H[Hermes Agent]
    H -- "MCP + authco token" --> R["restauco /restauco-api/mcp/&lt;restaurant&gt;"]
    R --> DB[(Postgres)]
```

## Sales tools

| Tool | Who | What it does |
|---|---|---|
| `list_products` | Owner, waiter | The published menu, with dish ids, prices, availability and option ids. |
| `find_products` | Owner, waiter | Finds products by name. Accents, case and plurals don't matter. |
| `list_payment_methods` | Owner, waiter | The active payment methods and their ids. |
| `record_counter_sale` | Owner, waiter | Charges a sale with no table. It counts in the sales report at once and skips the kitchen. |
| `list_counter_sales` | Owner, waiter | The latest counter sales, newest first. |
| `cancel_counter_sale` | Owner | Voids a counter sale recorded by mistake. |

Guarantees that hold whatever the assistant sends:

- **Unknown products:** if any line has a product id that doesn't exist, the whole sale is rejected and nothing is recorded. The error is `UNKNOWN_PRODUCT: Unknown product id 999`.
- **Unavailable products:** a product that is hidden or sold out is rejected the same way, with `DISH_UNAVAILABLE`.
- **Prices:** names and prices always come from the menu, never from the caller.
- **Payments:** they must add up to the total. A single method with no amount pays the whole sale.
- **Retries:** a repeated `clientRef` (for example the WhatsApp message id) returns the sale that is already recorded (`"replayed": true`) and doesn't record it a second time.

A counter sale is stored as a bill of kind `COUNTER` with one ticket whose source is `COUNTER`, already delivered. That way the sales report counts it like any other paid bill. Voiding it removes it from the report.

## Connect Hermes

1. The person who connects must be a member of the restaurant (owner or waiter) in restauco. They log in with the same Google account they use for the panel.
2. Add the server to `~/.hermes/config.yaml`:

   ```yaml
   mcp_servers:
     restauco:
       url: https://<host>/restauco-api/mcp/<restaurant-slug>
       auth: oauth
       tools:
         include: [list_products, find_products, list_payment_methods,
                   record_counter_sale, list_counter_sales, cancel_counter_sale]
   ```

3. Log in once: `hermes mcp login restauco`. Hermes discovers authco from the server's `WWW-Authenticate` / `/.well-known/oauth-protected-resource` metadata, registers itself (dynamic client registration) and opens the browser.
   - authco accepts loopback redirect URIs on any port (`http://127.0.0.1:*`, `http://localhost:*`).
   - If Hermes runs on a headless server, do the login where a browser can reach that loopback port, for example over an SSH port forward.
4. Connect the WhatsApp gateway (`hermes gateway setup`) and reload the servers (`/reload-mcp`).

`tools.include` keeps the chat assistant limited to sales. Drop it to also give it the read tools: `get_sales_report`, `get_floor`, `list_active_orders` and the others.

## Suggested assistant instructions

The server already sends these rules in its MCP `instructions`. Repeat them in the Hermes persona if the model skips them:

- Resolve every product with `find_products`, and only use the `dishId` values it returns.
- If nothing matches, the restaurant doesn't sell that product. Say so and record nothing.
- If several products match, ask which one.
- Before recording, confirm the products, quantities, total and payment method.
- Send the message id as `clientRef`.
