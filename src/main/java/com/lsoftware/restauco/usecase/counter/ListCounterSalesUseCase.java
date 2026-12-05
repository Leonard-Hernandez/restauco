package com.lsoftware.restauco.usecase.counter;

import com.lsoftware.restauco.entity.floor.gateway.SessionGateway;
import com.lsoftware.restauco.entity.floor.model.TableSession;
import com.lsoftware.restauco.entity.order.gateway.TicketGateway;
import com.lsoftware.restauco.entity.order.model.OrderTicket;
import com.lsoftware.restauco.usecase.counter.dto.CounterSale;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** The latest counter sales, newest first (voided ones included, flagged by their status). */
@Component
@RequiredArgsConstructor
public class ListCounterSalesUseCase {

    static final int MAX_LIMIT = 50;

    private final SessionGateway sessions;
    private final TicketGateway tickets;

    @Transactional(readOnly = true)
    public List<CounterSale> recent(int limit) {
        List<TableSession> found = sessions.findRecentCounterSales(Math.clamp(limit, 1, MAX_LIMIT));
        if (found.isEmpty()) return List.of();
        Map<Long, OrderTicket> bySession = tickets.findBySessions(found.stream().map(TableSession::id).toList()).stream()
                .collect(Collectors.toMap(OrderTicket::sessionId, Function.identity(), (a, b) -> a));
        return found.stream().map(s -> new CounterSale(s, bySession.get(s.id()))).toList();
    }
}
