package com.lsoftware.restauco.infrastructure.mcp;

import com.lsoftware.restauco.entity.floor.model.Payment;
import com.lsoftware.restauco.entity.floor.model.PaymentMethod;
import com.lsoftware.restauco.entity.floor.model.TableSession;
import com.lsoftware.restauco.entity.member.model.MemberRole;
import com.lsoftware.restauco.entity.member.model.TenantMember;
import com.lsoftware.restauco.entity.menu.model.Dish;
import com.lsoftware.restauco.entity.menu.model.ModifierGroup;
import com.lsoftware.restauco.entity.menu.model.ModifierOption;
import com.lsoftware.restauco.entity.order.exception.InvalidOrderException;
import com.lsoftware.restauco.entity.order.model.OrderTicket;
import com.lsoftware.restauco.entity.order.model.TicketItem;
import com.lsoftware.restauco.usecase.counter.CancelCounterSaleUseCase;
import com.lsoftware.restauco.usecase.counter.ListCounterSalesUseCase;
import com.lsoftware.restauco.usecase.counter.RecordCounterSaleUseCase;
import com.lsoftware.restauco.usecase.counter.dto.CounterSale;
import com.lsoftware.restauco.usecase.floor.CloseSessionUseCase.PaymentPart;
import com.lsoftware.restauco.usecase.floor.ManagePaymentMethodUseCase;
import com.lsoftware.restauco.usecase.menu.FindProductsUseCase;
import com.lsoftware.restauco.usecase.menu.dto.Product;
import com.lsoftware.restauco.usecase.order.dto.OrderLine;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class SalesToolsTest {

    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-05T18:00:00Z");
    private static final TenantMember OWNER = member(MemberRole.OWNER);
    private static final TenantMember WAITER = member(MemberRole.WAITER);
    private static final TenantMember COOK = member(MemberRole.COOK);

    private final FindProductsUseCase products = mock(FindProductsUseCase.class);
    private final ManagePaymentMethodUseCase methods = mock(ManagePaymentMethodUseCase.class);
    private final RecordCounterSaleUseCase record = mock(RecordCounterSaleUseCase.class);
    private final ListCounterSalesUseCase list = mock(ListCounterSalesUseCase.class);
    private final CancelCounterSaleUseCase cancel = mock(CancelCounterSaleUseCase.class);
    private final SalesTools tools = new SalesTools(products, methods, record, list, cancel);

    @Test
    void theFloorTeamRecordsSalesAndOnlyTheOwnerCancelsThem() {
        assertThat(names(OWNER)).containsExactly("list_products", "find_products", "list_payment_methods",
                "record_counter_sale", "list_counter_sales", "cancel_counter_sale");
        assertThat(names(WAITER)).containsExactly("list_products", "find_products", "list_payment_methods",
                "record_counter_sale", "list_counter_sales");
        assertThat(names(COOK)).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void writeToolsAnnounceWhatTheyDo() {
        assertThat((Map<String, Object>) tool("record_counter_sale").descriptor().get("annotations"))
                .containsEntry("readOnlyHint", false).containsEntry("destructiveHint", false)
                .containsEntry("idempotentHint", false);
        assertThat((Map<String, Object>) tool("cancel_counter_sale").descriptor().get("annotations"))
                .containsEntry("readOnlyHint", false).containsEntry("destructiveHint", true);
        assertThat((Map<String, Object>) tool("find_products").descriptor().get("annotations"))
                .containsEntry("readOnlyHint", true).containsEntry("destructiveHint", false);
    }

    @Test
    @SuppressWarnings("unchecked")
    void findProductsGivesTheIdsNeededToSell() {
        Dish arepa = new Dish(7L, 1L, "Arepa con 2 rellenos", null, 15000, null, true, true, 1, List.of(), List.of(),
                List.of(new ModifierGroup("rellenos", "Rellenos", 2, 2, List.of(
                        new ModifierOption("pollo", "Pollo", 0), new ModifierOption("queso", "Queso extra", 2000)))));
        when(products.find("arepa", 10)).thenReturn(List.of(new Product(arepa, "Arepas")));

        var found = (List<Map<String, Object>>) call("find_products", Map.of("query", "arepa"), WAITER);

        assertThat(found).hasSize(1);
        assertThat(found.getFirst()).containsEntry("dishId", 7L).containsEntry("name", "Arepa con 2 rellenos")
                .containsEntry("category", "Arepas").containsEntry("price", 15000L).containsEntry("available", true);
        var group = ((List<Map<String, Object>>) found.getFirst().get("modifierGroups")).getFirst();
        assertThat(group).containsEntry("id", "rellenos").containsEntry("min", 2).containsEntry("max", 2);
        assertThat((List<Map<String, Object>>) group.get("options")).extracting(o -> o.get("id") + ":" + o.get("priceDelta"))
                .containsExactly("pollo:0", "queso:2000");
    }

    @Test
    void listProductsPassesItsFilters() {
        when(products.list("Bebidas", true)).thenReturn(List.of());

        assertThat(call("list_products", Map.of("category", "Bebidas", "onlyAvailable", true), OWNER)).isEqualTo(List.of());
        verify(products).list("Bebidas", true);
    }

    @Test
    @SuppressWarnings("unchecked")
    void recordsTheSaleAsTheMemberAndConfirmsWhatWasCharged() {
        TableSession session = TableSession.openCounter("wa-1", NOW)
                .close(List.of(new Payment(1L, "Efectivo", 6000)), 6000, "sub-ana", NOW);
        OrderTicket ticket = OrderTicket.forCounter(15L, "sub-ana",
                List.of(new TicketItem(3L, "Empanada", 3000, 2, null, List.of(), List.of())), NOW);
        when(record.execute(any(), any(), any(), any())).thenReturn(new CounterSale(withId(session, 15L), ticket));

        var result = (Map<String, Object>) call("record_counter_sale", Map.of(
                "lines", List.of(Map.of("dishId", 3, "qty", 2, "selections", Map.of("rellenos", List.of("pollo")))),
                "payments", List.of(Map.of("paymentMethodId", 1)),
                "clientRef", "wa-1"), WAITER);

        ArgumentCaptor<List<OrderLine>> lines = ArgumentCaptor.forClass(List.class);
        verify(record).execute(lines.capture(), eq(List.of(new PaymentPart(1L, null))), eq("wa-1"), eq("sub-ana"));
        assertThat(lines.getValue()).containsExactly(
                new OrderLine(3L, 2, null, List.of(), Map.of("rellenos", List.of("pollo"))));
        assertThat(result).containsEntry("saleId", 15L).containsEntry("status", "CLOSED").containsEntry("total", 6000L)
                .containsEntry("replayed", false);
        assertThat((List<Map<String, Object>>) result.get("items")).extracting(i -> i.get("qty") + " " + i.get("name"))
                .containsExactly("2 Empanada");
    }

    @Test
    void aLineWithoutQuantityIsRejectedBeforeRecording() {
        assertThatThrownBy(() -> call("record_counter_sale", Map.of(
                "lines", List.of(Map.of("dishId", 3)), "payments", List.of(Map.of("paymentMethodId", 1))), OWNER))
                .hasMessageContaining("qty");
        verifyNoInteractions(record);
    }

    @Test
    void domainErrorsReachTheCaller() {
        when(record.execute(any(), any(), any(), any()))
                .thenThrow(new InvalidOrderException("UNKNOWN_PRODUCT", "Unknown product id 999"));

        assertThatThrownBy(() -> call("record_counter_sale", Map.of(
                "lines", List.of(Map.of("dishId", 999, "qty", 1)), "payments", List.of(Map.of("paymentMethodId", 1))), OWNER))
                .isInstanceOf(InvalidOrderException.class).hasMessage("Unknown product id 999");
    }

    @Test
    void cancelsAsTheOwner() {
        TableSession session = withId(TableSession.openCounter(null, NOW), 15L).cancel("sub-ana", NOW);
        when(cancel.execute(15L, "duplicada", "sub-ana")).thenReturn(new CounterSale(session, null));

        call("cancel_counter_sale", Map.of("saleId", 15, "reason", "duplicada"), OWNER);

        verify(cancel).execute(15L, "duplicada", "sub-ana");
    }

    @Test
    void paymentMethodsAreTheActiveOnes() {
        when(methods.listActive()).thenReturn(List.of(new PaymentMethod(1L, "Efectivo", 0, true)));

        assertThat(call("list_payment_methods", Map.of(), WAITER).toString()).contains("Efectivo");
    }

    private List<String> names(TenantMember member) {
        return tools.tools().stream().filter(t -> t.allows(member)).map(McpTool::name).toList();
    }

    private McpTool tool(String name) {
        return tools.tools().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow();
    }

    private Object call(String name, Map<String, Object> args, TenantMember member) {
        return tool(name).handler().apply(new McpArgs(args), member);
    }

    private static TenantMember member(MemberRole role) {
        return new TenantMember(1L, "ana@example.com", "sub-ana", "Ana", role);
    }

    private static TableSession withId(TableSession s, long id) {
        return new TableSession(id, s.tableId(), s.status(), s.openedAt(), s.closedAt(), s.closedBy(), s.paymentMethodId(),
                s.paymentMethodName(), s.total(), s.payments(), s.deliveryFee(), s.kind(), s.clientRef());
    }
}
