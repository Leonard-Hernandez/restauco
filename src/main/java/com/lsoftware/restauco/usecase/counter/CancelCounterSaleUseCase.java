package com.lsoftware.restauco.usecase.counter;

import com.lsoftware.restauco.entity.exception.DomainException;
import com.lsoftware.restauco.entity.floor.exception.SessionNotFoundException;
import com.lsoftware.restauco.entity.floor.gateway.SessionGateway;
import com.lsoftware.restauco.entity.floor.model.SessionStatus;
import com.lsoftware.restauco.entity.floor.model.TableSession;
import com.lsoftware.restauco.entity.order.gateway.OrderEventGateway;
import com.lsoftware.restauco.entity.order.gateway.TicketGateway;
import com.lsoftware.restauco.entity.order.model.OrderTicket;
import com.lsoftware.restauco.usecase.counter.dto.CounterSale;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;

/** Undoes a counter sale recorded by mistake: it stops counting in the sales report. */
@Component
@RequiredArgsConstructor
public class CancelCounterSaleUseCase {

    private final SessionGateway sessions;
    private final TicketGateway tickets;
    private final OrderEventGateway events;
    private final Clock clock;

    @Transactional
    public CounterSale execute(Long saleId, String reason, String cancelledBy) {
        TableSession session = sessions.findById(saleId)
                .filter(TableSession::isCounter)
                .orElseThrow(SessionNotFoundException::new);
        if (session.status() == SessionStatus.CANCELLED) {
            throw new DomainException("SALE_ALREADY_CANCELLED", "This sale was already cancelled");
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        TableSession cancelled = sessions.save(session.cancel(cancelledBy, now));
        OrderTicket ticket = tickets.findBySession(saleId).stream()
                .map(t -> tickets.save(t.voidCounterSale(reason, now)))
                .reduce((first, second) -> first)
                .orElse(null);
        if (ticket != null) events.ticketChanged(ticket);
        return new CounterSale(cancelled, ticket);
    }
}
