package com.lsoftware.restauco.usecase.counter;

import com.lsoftware.restauco.entity.floor.gateway.SessionGateway;
import com.lsoftware.restauco.entity.floor.model.Payment;
import com.lsoftware.restauco.entity.floor.model.TableSession;
import com.lsoftware.restauco.entity.order.gateway.TicketGateway;
import com.lsoftware.restauco.entity.order.model.OrderTicket;
import com.lsoftware.restauco.usecase.counter.dto.CounterSale;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ListCounterSalesUseCaseTest {

    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-05T18:00:00Z");

    private final SessionGateway sessions = mock(SessionGateway.class);
    private final TicketGateway tickets = mock(TicketGateway.class);
    private final ListCounterSalesUseCase useCase = new ListCounterSalesUseCase(sessions, tickets);

    @Test
    void pairsEachSaleWithItsTicketKeepingNewestFirst() {
        TableSession newest = sale(2L).cancel("sub", NOW);
        TableSession older = sale(1L);
        when(sessions.findRecentCounterSales(10)).thenReturn(List.of(newest, older));
        when(tickets.findBySessions(List.of(2L, 1L))).thenReturn(List.of(
                OrderTicket.forCounter(1L, "sub", List.of(), NOW), OrderTicket.forCounter(2L, "sub", List.of(), NOW)));

        List<CounterSale> sales = useCase.recent(10);

        assertThat(sales).extracting(s -> s.session().id()).containsExactly(2L, 1L);
        assertThat(sales).allMatch(s -> s.ticket().sessionId().equals(s.session().id()));
    }

    @Test
    void clampsTheLimit() {
        when(sessions.findRecentCounterSales(any(Integer.class))).thenReturn(List.of());

        useCase.recent(0);
        useCase.recent(500);

        verify(sessions).findRecentCounterSales(1);
        verify(sessions).findRecentCounterSales(50);
        verifyNoInteractions(tickets);
    }

    private static TableSession sale(long id) {
        TableSession s = TableSession.openCounter(null, NOW).close(List.of(new Payment(1L, "Efectivo", 3000)), 3000, "sub", NOW);
        return new TableSession(id, null, s.status(), s.openedAt(), s.closedAt(), s.closedBy(), s.paymentMethodId(),
                s.paymentMethodName(), s.total(), s.payments(), 0, s.kind(), null);
    }
}
