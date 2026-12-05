package com.lsoftware.restauco.usecase.counter;

import com.lsoftware.restauco.entity.exception.DomainException;
import com.lsoftware.restauco.entity.floor.exception.SessionNotFoundException;
import com.lsoftware.restauco.entity.floor.gateway.SessionGateway;
import com.lsoftware.restauco.entity.floor.model.Payment;
import com.lsoftware.restauco.entity.floor.model.SessionStatus;
import com.lsoftware.restauco.entity.floor.model.TableSession;
import com.lsoftware.restauco.entity.order.gateway.OrderEventGateway;
import com.lsoftware.restauco.entity.order.gateway.TicketGateway;
import com.lsoftware.restauco.entity.order.model.OrderTicket;
import com.lsoftware.restauco.entity.order.model.TicketItem;
import com.lsoftware.restauco.entity.order.model.TicketStatus;
import com.lsoftware.restauco.usecase.counter.dto.CounterSale;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CancelCounterSaleUseCaseTest {

    private static final OffsetDateTime SOLD = OffsetDateTime.parse("2026-12-05T18:00:00Z");
    private static final Instant NOW = Instant.parse("2026-12-05T18:10:00Z");
    private static final List<TicketItem> ITEMS = List.of(new TicketItem(1L, "Empanada", 3000, 2, null, List.of(), List.of()));

    private final SessionGateway sessions = mock(SessionGateway.class);
    private final TicketGateway tickets = mock(TicketGateway.class);
    private final OrderEventGateway events = mock(OrderEventGateway.class);
    private final CancelCounterSaleUseCase useCase = new CancelCounterSaleUseCase(sessions, tickets, events,
            Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void setUp() {
        when(sessions.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(tickets.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void voidsTheSaleSoItLeavesTheReports() {
        TableSession sold = counterSale(9L);
        when(sessions.findById(9L)).thenReturn(Optional.of(sold));
        when(tickets.findBySession(9L)).thenReturn(List.of(withId(OrderTicket.forCounter(9L, "owner-sub", ITEMS, SOLD))));

        CounterSale cancelled = useCase.execute(9L, "registrada dos veces", "owner-sub");

        assertThat(cancelled.session().status()).isEqualTo(SessionStatus.CANCELLED);
        assertThat(cancelled.session().total()).isZero();
        assertThat(cancelled.session().payments()).isEmpty();
        assertThat(cancelled.ticket().status()).isEqualTo(TicketStatus.CANCELLED);
        assertThat(cancelled.ticket().cancelReason()).isEqualTo("registrada dos veces");
        assertThat(cancelled.ticket().cancelledAt()).isEqualTo(OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC));
        verify(events).ticketChanged(cancelled.ticket());
    }

    @Test
    void aTableBillIsNotACounterSale() {
        when(sessions.findById(5L)).thenReturn(Optional.of(
                new TableSession(5L, 7L, SessionStatus.CLOSED, SOLD, SOLD, "w", 1L, "Efectivo", 3000L, List.of())));

        assertThatThrownBy(() -> useCase.execute(5L, null, "owner-sub")).isInstanceOf(SessionNotFoundException.class);
        verify(sessions, never()).save(any());
    }

    @Test
    void cannotCancelTwice() {
        when(sessions.findById(9L)).thenReturn(Optional.of(counterSale(9L).cancel("owner-sub", SOLD)));

        assertThatThrownBy(() -> useCase.execute(9L, null, "owner-sub"))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("SALE_ALREADY_CANCELLED");
        verify(sessions, never()).save(any());
    }

    private static TableSession counterSale(long id) {
        TableSession s = TableSession.openCounter(null, SOLD).close(List.of(new Payment(1L, "Efectivo", 6000)), 6000,
                "owner-sub", SOLD);
        return new TableSession(id, null, s.status(), s.openedAt(), s.closedAt(), s.closedBy(), s.paymentMethodId(),
                s.paymentMethodName(), s.total(), s.payments(), 0, s.kind(), null);
    }

    private static OrderTicket withId(OrderTicket t) {
        return new OrderTicket(30L, t.sessionId(), null, null, null, t.status(), t.source(), t.waiterSub(), t.items(),
                t.total(), t.createdAt(), t.sentAt(), null, null, t.deliveredAt(), null, null, 0L);
    }
}
