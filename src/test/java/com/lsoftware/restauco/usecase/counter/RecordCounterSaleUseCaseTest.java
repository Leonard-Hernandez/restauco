package com.lsoftware.restauco.usecase.counter;

import com.lsoftware.restauco.entity.floor.exception.PaymentsDoNotMatchTotalException;
import com.lsoftware.restauco.entity.floor.gateway.PaymentMethodGateway;
import com.lsoftware.restauco.entity.floor.gateway.SessionGateway;
import com.lsoftware.restauco.entity.floor.model.Payment;
import com.lsoftware.restauco.entity.floor.model.PaymentMethod;
import com.lsoftware.restauco.entity.floor.model.SessionKind;
import com.lsoftware.restauco.entity.floor.model.SessionStatus;
import com.lsoftware.restauco.entity.floor.model.TableSession;
import com.lsoftware.restauco.entity.menu.gateway.DishGateway;
import com.lsoftware.restauco.entity.menu.model.Dish;
import com.lsoftware.restauco.entity.order.exception.InvalidOrderException;
import com.lsoftware.restauco.entity.order.gateway.OrderEventGateway;
import com.lsoftware.restauco.entity.order.gateway.TicketGateway;
import com.lsoftware.restauco.entity.order.model.OrderTicket;
import com.lsoftware.restauco.entity.order.model.TicketSource;
import com.lsoftware.restauco.entity.order.model.TicketStatus;
import com.lsoftware.restauco.usecase.counter.dto.CounterSale;
import com.lsoftware.restauco.usecase.floor.CloseSessionUseCase.PaymentPart;
import com.lsoftware.restauco.usecase.floor.PaymentSplitter;
import com.lsoftware.restauco.usecase.order.OrderPricer;
import com.lsoftware.restauco.usecase.order.dto.OrderLine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class RecordCounterSaleUseCaseTest {

    private static final Instant NOW = Instant.parse("2026-12-05T18:00:00Z");

    private static final Dish EMPANADA = new Dish(1L, 1L, "Empanada de carne", null, 3000, null, true, true, 1,
            List.of(), List.of(), List.of());
    private static final Dish GASEOSA = new Dish(2L, 2L, "Coca-Cola 400ml", null, 4000, null, true, true, 1,
            List.of(), List.of(), List.of());
    private static final Dish AGOTADA = new Dish(3L, 1L, "Arepa Catira", null, 15000, null, false, true, 2,
            List.of(), List.of(), List.of());
    private static final Dish OCULTA = new Dish(4L, 1L, "Plato viejo", null, 9000, null, true, false, 3,
            List.of(), List.of(), List.of());

    private final SessionGateway sessions = mock(SessionGateway.class);
    private final TicketGateway tickets = mock(TicketGateway.class);
    private final DishGateway dishes = mock(DishGateway.class);
    private final PaymentMethodGateway methods = mock(PaymentMethodGateway.class);
    private final OrderEventGateway events = mock(OrderEventGateway.class);
    private final RecordCounterSaleUseCase useCase = new RecordCounterSaleUseCase(sessions, tickets, dishes,
            new OrderPricer(dishes), new PaymentSplitter(methods), events, Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        List<Dish> menu = List.of(EMPANADA, GASEOSA, AGOTADA, OCULTA);
        when(dishes.findAllById(any())).thenAnswer(inv -> menu.stream()
                .filter(d -> ((Collection<Long>) inv.getArgument(0)).contains(d.id())).toList());
        when(methods.findById(1L)).thenReturn(Optional.of(new PaymentMethod(1L, "Efectivo", 0, true)));
        when(methods.findById(2L)).thenReturn(Optional.of(new PaymentMethod(2L, "Nequi", 1, true)));
        AtomicLong ids = new AtomicLong(40);
        when(sessions.save(any())).thenAnswer(inv -> withId(inv.getArgument(0), ids.incrementAndGet()));
        when(tickets.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(sessions.findByClientRef(any())).thenReturn(Optional.empty());
    }

    @Test
    void chargesTheSaleAtOnceWithMenuPrices() {
        CounterSale sale = useCase.execute(
                List.of(line(1L, 2), line(2L, 1)), List.of(new PaymentPart(1L, null)), "wa-123", "owner-sub");

        TableSession session = sale.session();
        assertThat(session.kind()).isEqualTo(SessionKind.COUNTER);
        assertThat(session.status()).isEqualTo(SessionStatus.CLOSED);
        assertThat(session.tableId()).isNull();
        assertThat(session.total()).isEqualTo(10000);
        assertThat(session.payments()).containsExactly(new Payment(1L, "Efectivo", 10000));
        assertThat(session.closedBy()).isEqualTo("owner-sub");
        assertThat(session.clientRef()).isEqualTo("wa-123");
        assertThat(session.closedAt()).isEqualTo(OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC));

        OrderTicket ticket = sale.ticket();
        assertThat(ticket.sessionId()).isEqualTo(session.id());
        assertThat(ticket.source()).isEqualTo(TicketSource.COUNTER);
        assertThat(ticket.status()).isEqualTo(TicketStatus.DELIVERED);
        assertThat(ticket.total()).isEqualTo(10000);
        assertThat(ticket.items()).extracting(i -> i.name() + " x" + i.qty() + " @" + i.unitPrice())
                .containsExactly("Empanada de carne x2 @3000", "Coca-Cola 400ml x1 @4000");
        verify(events).ticketChanged(ticket);
    }

    @Test
    void splitsThePaymentBetweenMethods() {
        CounterSale sale = useCase.execute(List.of(line(1L, 2), line(2L, 1)),
                List.of(new PaymentPart(1L, 6000L), new PaymentPart(2L, 4000L)), null, "waiter-sub");

        assertThat(sale.session().payments()).containsExactly(
                new Payment(1L, "Efectivo", 6000), new Payment(2L, "Nequi", 4000));
        assertThat(sale.session().paymentMethodName()).isEqualTo("Efectivo + Nequi");
    }

    @Test
    void aRetriedCallReturnsTheSaleAlreadyRecorded() {
        TableSession recorded = withId(TableSession.openCounter("wa-123", OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC)), 7L);
        OrderTicket ticket = OrderTicket.forCounter(7L, "owner-sub", List.of(), OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC));
        when(sessions.findByClientRef("wa-123")).thenReturn(Optional.of(recorded));
        when(tickets.findBySession(7L)).thenReturn(List.of(ticket));

        CounterSale sale = useCase.execute(List.of(line(1L, 2)), List.of(new PaymentPart(1L, null)), "wa-123", "owner-sub");

        assertThat(sale.session()).isSameAs(recorded);
        assertThat(sale.ticket()).isSameAs(ticket);
        assertThat(sale.replayed()).isTrue();
        verify(sessions, never()).save(any());
        verify(tickets, never()).save(any());
    }

    @Test
    void anUnknownProductRejectsTheWholeSale() {
        assertThatThrownBy(() -> useCase.execute(List.of(line(1L, 1), line(999L, 1)),
                List.of(new PaymentPart(1L, null)), null, "owner-sub"))
                .isInstanceOf(InvalidOrderException.class)
                .hasMessage("Unknown product id 999")
                .extracting("code").isEqualTo("UNKNOWN_PRODUCT");
        verifyNothingSaved();
    }

    @Test
    void aSoldOutProductRejectsTheWholeSale() {
        assertThatThrownBy(() -> useCase.execute(List.of(line(3L, 1)), List.of(new PaymentPart(1L, null)), null, "owner-sub"))
                .isInstanceOf(InvalidOrderException.class)
                .hasMessageContaining("Arepa Catira is not available");
        verifyNothingSaved();
    }

    @Test
    void aProductTakenOffTheMenuRejectsTheWholeSale() {
        assertThatThrownBy(() -> useCase.execute(List.of(line(4L, 1)), List.of(new PaymentPart(1L, null)), null, "owner-sub"))
                .isInstanceOf(InvalidOrderException.class)
                .hasMessageContaining("Plato viejo is not available");
        verifyNothingSaved();
    }

    @Test
    void paymentsThatDoNotAddUpRecordNothing() {
        assertThatThrownBy(() -> useCase.execute(List.of(line(1L, 1)), List.of(new PaymentPart(1L, 1000L)), null, "owner-sub"))
                .isInstanceOf(PaymentsDoNotMatchTotalException.class);
        verifyNothingSaved();
    }

    @Test
    void aClientRefLongerThanTheColumnIsRejected() {
        assertThatThrownBy(() -> useCase.execute(List.of(line(1L, 1)), List.of(new PaymentPart(1L, null)),
                "x".repeat(65), "owner-sub"))
                .isInstanceOf(InvalidOrderException.class)
                .extracting("code").isEqualTo("INVALID_CLIENT_REF");
        verifyNothingSaved();
    }

    private void verifyNothingSaved() {
        verify(sessions, never()).save(any());
        verify(tickets, never()).save(any());
        verifyNoInteractions(events);
    }

    private static OrderLine line(Long dishId, int qty) {
        return new OrderLine(dishId, qty, null, List.of(), null);
    }

    private static TableSession withId(TableSession s, long id) {
        return new TableSession(id, s.tableId(), s.status(), s.openedAt(), s.closedAt(), s.closedBy(), s.paymentMethodId(),
                s.paymentMethodName(), s.total(), s.payments(), s.deliveryFee(), s.kind(), s.clientRef());
    }
}
