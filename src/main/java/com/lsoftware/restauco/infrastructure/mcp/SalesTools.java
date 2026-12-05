package com.lsoftware.restauco.infrastructure.mcp;

import com.lsoftware.restauco.entity.exception.DomainException;
import com.lsoftware.restauco.entity.floor.model.TableSession;
import com.lsoftware.restauco.entity.member.model.MemberRole;
import com.lsoftware.restauco.entity.menu.model.Dish;
import com.lsoftware.restauco.entity.menu.model.ModifierGroup;
import com.lsoftware.restauco.entity.menu.model.ModifierOption;
import com.lsoftware.restauco.entity.order.model.OrderTicket;
import com.lsoftware.restauco.entity.order.model.TicketItem;
import com.lsoftware.restauco.entity.order.model.TicketItemModifier;
import com.lsoftware.restauco.usecase.counter.CancelCounterSaleUseCase;
import com.lsoftware.restauco.usecase.counter.ListCounterSalesUseCase;
import com.lsoftware.restauco.usecase.counter.RecordCounterSaleUseCase;
import com.lsoftware.restauco.usecase.counter.dto.CounterSale;
import com.lsoftware.restauco.usecase.floor.CloseSessionUseCase.PaymentPart;
import com.lsoftware.restauco.usecase.floor.ManagePaymentMethodUseCase;
import com.lsoftware.restauco.usecase.menu.FindProductsUseCase;
import com.lsoftware.restauco.usecase.menu.dto.Product;
import com.lsoftware.restauco.usecase.order.dto.OrderLine;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.lsoftware.restauco.entity.member.model.MemberRole.OWNER;
import static com.lsoftware.restauco.entity.member.model.MemberRole.WAITER;

/**
 * Recording sales from a chat (e.g. an assistant on WhatsApp): look products up, then charge a
 * counter sale. The server checks every product against the menu, so a sale of something that
 * is not sold is rejected whole, whatever the assistant sends.
 */
@Component
@RequiredArgsConstructor
public class SalesTools {

    private static final Set<MemberRole> FLOOR = Set.of(OWNER, WAITER);
    private static final int DEFAULT_RESULTS = 10;

    private final FindProductsUseCase products;
    private final ManagePaymentMethodUseCase paymentMethods;
    private final RecordCounterSaleUseCase recordSale;
    private final ListCounterSalesUseCase listSales;
    private final CancelCounterSaleUseCase cancelSale;

    public List<McpTool> tools() {
        return List.of(
                new McpTool("list_products", "Productos",
                        "Everything the restaurant sells (the published menu), in menu order: dishId, name, category, "
                                + "price in whole pesos, whether it can be sold right now, and the option groups to choose "
                                + "from (with group and option ids). Use it to show the catalog; to resolve a name the user "
                                + "wrote, prefer find_products.",
                        Schemas.object()
                                .string("category", "Only this category, by name (e.g. Bebidas)", false)
                                .bool("onlyAvailable", "true = leave out what is sold out; default false", false)
                                .build(),
                        FLOOR, true,
                        (a, member) -> products.list(a.string("category"), a.bool("onlyAvailable", false)).stream()
                                .map(SalesTools::product).toList()),
                new McpTool("find_products", "Buscar productos",
                        "Finds products by name, ignoring accents, case and plurals; every word must match "
                                + "(\"empanadas carne\" finds \"Empanada de carne\"). Returns the same fields as list_products. "
                                + "Resolve EVERY product of a sale with this before record_counter_sale. If nothing matches, "
                                + "the restaurant does not sell it: tell the user instead of recording it. If several match, "
                                + "ask which one.",
                        Schemas.object()
                                .string("query", "Product name or part of it, as the user wrote it", true)
                                .integer("limit", "Maximum results, 1-25; default 10", false)
                                .build(),
                        FLOOR, true,
                        (a, member) -> products.find(a.requiredString("query"),
                                a.integer("limit") != null ? a.integer("limit") : DEFAULT_RESULTS).stream()
                                .map(SalesTools::product).toList()),
                new McpTool("list_payment_methods", "Medios de pago",
                        "The payment methods the restaurant accepts (e.g. Efectivo, Nequi, Tarjeta) with their ids, "
                                + "to fill the payments of record_counter_sale.",
                        Schemas.object().build(),
                        FLOOR, true,
                        (a, member) -> paymentMethods.listActive().stream()
                                .map(m -> Map.of("paymentMethodId", m.id(), "name", m.name())).toList()),
                McpTool.create("record_counter_sale", "Registrar venta de mostrador",
                        "Records and charges a sale with no table (over the counter, takeaway, or reported later), so it "
                                + "counts in the sales report at once and never goes to the kitchen. Use only dishIds "
                                + "returned by find_products or list_products, never invented ones. Prices come from the "
                                + "menu. Before calling, confirm with the user the products, quantities, total and payment "
                                + "method. With one payment method the amount can be left out (it pays the whole sale); "
                                + "with several, amounts must add up to the total. Send clientRef (e.g. the chat message id) "
                                + "so a retry does not record the sale twice. If a product does not exist or is sold out, "
                                + "nothing is recorded and the error names it.",
                        Schemas.object()
                                .array("lines", "What was sold", lineSchema(), true)
                                .array("payments", "How it was paid (1 to 5 methods)", paymentSchema(), true)
                                .string("clientRef", "Idempotency key, up to 64 characters (e.g. the message id)", false)
                                .build(),
                        FLOOR,
                        (a, member) -> sale(recordSale.execute(lines(a), payments(a), a.string("clientRef"),
                                member.authcoSub()))),
                new McpTool("list_counter_sales", "Ventas de mostrador recientes",
                        "The latest counter sales, newest first, with items, total, payments and status (CLOSED = "
                                + "charged, CANCELLED = voided). Use it to confirm what was recorded or to find the sale "
                                + "to cancel.",
                        Schemas.object().integer("limit", "How many, 1-50; default 10", false).build(),
                        FLOOR, true,
                        (a, member) -> listSales.recent(a.integer("limit") != null ? a.integer("limit") : DEFAULT_RESULTS)
                                .stream().map(SalesTools::sale).toList()),
                McpTool.destroy("cancel_counter_sale", "Anular venta de mostrador",
                        "Voids a counter sale recorded by mistake (e.g. registered twice): it stops counting in the sales "
                                + "report. Cannot be undone; to record it again use a new clientRef (the old one keeps returning "
                                + "the voided sale). Confirm with the user first.",
                        Schemas.object()
                                .integer("saleId", "The saleId returned by record_counter_sale or list_counter_sales", true)
                                .string("reason", "Why it is voided", false)
                                .build(),
                        Set.of(OWNER),
                        (a, member) -> sale(cancelSale.execute(a.requiredId("saleId"), a.string("reason"),
                                member.authcoSub()))));
    }

    private static Map<String, Object> lineSchema() {
        return Schemas.object()
                .integer("dishId", "Product id from find_products", true)
                .integer("qty", "Units, 1-20", true)
                .string("note", "Optional note, up to 140 characters", false)
                .array("removedIngredientIds", "Ingredients left out (ids from get_menu)",
                        Map.of("type", "integer"), false)
                .stringListMap("selections", "Option group id -> chosen option ids, for products with options", false)
                .build();
    }

    private static Map<String, Object> paymentSchema() {
        return Schemas.object()
                .integer("paymentMethodId", "From list_payment_methods", true)
                .integer("amount", "Whole pesos paid with this method; leave out when there is only one method", false)
                .build();
    }

    private static List<OrderLine> lines(McpArgs a) {
        return a.objects("lines").stream().map(l -> {
            Integer qty = l.integer("qty");
            if (qty == null) throw new DomainException("INVALID_ARGUMENT", "Missing argument: qty");
            return new OrderLine(l.requiredId("dishId"), qty, l.string("note"), l.ids("removedIngredientIds"),
                    l.stringLists("selections"));
        }).toList();
    }

    private static List<PaymentPart> payments(McpArgs a) {
        return a.objects("payments").stream()
                .map(p -> new PaymentPart(p.requiredId("paymentMethodId"), p.id("amount")))
                .toList();
    }

    private static Map<String, Object> product(Product p) {
        Dish d = p.dish();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("dishId", d.id());
        m.put("name", d.name());
        m.put("category", p.category());
        m.put("price", d.price());
        m.put("available", p.available());
        if (d.soldOutReason() != null) m.put("ranOut", d.soldOutReason());
        if (!d.modifiers().isEmpty()) m.put("modifierGroups", d.modifiers().stream().map(SalesTools::group).toList());
        return m;
    }

    private static Map<String, Object> group(ModifierGroup g) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", g.id());
        m.put("name", g.name());
        m.put("min", g.min());
        m.put("max", g.max());
        m.put("options", g.options().stream().map(SalesTools::option).toList());
        return m;
    }

    private static Map<String, Object> option(ModifierOption o) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", o.id());
        m.put("name", o.name());
        m.put("priceDelta", o.price());
        m.put("available", o.available());
        return m;
    }

    private static Map<String, Object> sale(CounterSale sale) {
        TableSession s = sale.session();
        OrderTicket t = sale.ticket();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("saleId", s.id());
        m.put("status", s.status().name());
        m.put("total", s.total());
        m.put("soldAt", s.openedAt());
        m.put("payments", s.payments().stream()
                .map(p -> Map.of("method", p.name(), "amount", p.amount())).toList());
        m.put("items", t == null ? List.of() : t.items().stream().map(SalesTools::item).toList());
        if (t != null && t.cancelReason() != null) m.put("cancelReason", t.cancelReason());
        m.put("replayed", sale.replayed());
        return m;
    }

    private static Map<String, Object> item(TicketItem i) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("qty", i.qty());
        m.put("name", i.name());
        m.put("unitPrice", i.unitPrice());
        m.put("lineTotal", i.lineTotal());
        if (!i.modifiers().isEmpty()) m.put("options", i.modifiers().stream().map(TicketItemModifier::name).toList());
        if (!i.removed().isEmpty()) m.put("without", i.removed());
        if (i.note() != null) m.put("note", i.note());
        return m;
    }
}
