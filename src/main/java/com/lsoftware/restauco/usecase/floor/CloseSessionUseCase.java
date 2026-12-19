package com.lsoftware.restauco.usecase.floor;

import com.lsoftware.restauco.entity.floor.exception.SessionClosedException;
import com.lsoftware.restauco.entity.floor.exception.SessionHasActiveTicketsException;
import com.lsoftware.restauco.entity.floor.exception.SessionNotFoundException;
import com.lsoftware.restauco.entity.floor.gateway.SessionGateway;
import com.lsoftware.restauco.entity.floor.model.Payment;
import com.lsoftware.restauco.entity.floor.model.TableSession;
import com.lsoftware.restauco.entity.order.gateway.OrderEventGateway;
import com.lsoftware.restauco.entity.order.gateway.TicketGateway;
import com.lsoftware.restauco.entity.order.model.OrderTicket;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;

/** Charges the bill with the method(s) the guest used and frees the table (a delivery adds its fee). */
@Component
@RequiredArgsConstructor
public class CloseSessionUseCase {

    /** amount null means "the rest of the bill", allowed only when paying with one method. */
    public record PaymentPart(Long methodId, Long amount) {}

    private final SessionGateway sessions;
    private final TicketGateway tickets;
    private final PaymentSplitter splitter;
    private final OrderEventGateway events;
    private final Clock clock;

    @Transactional
    public TableSession execute(Long sessionId, Long paymentMethodId, String closedBy) {
        return execute(sessionId, List.of(new PaymentPart(paymentMethodId, null)), closedBy);
    }

    @Transactional
    public TableSession execute(Long sessionId, List<PaymentPart> parts, String closedBy) {
        TableSession session = sessions.findById(sessionId).orElseThrow(SessionNotFoundException::new);
        if (!session.isOpen()) throw new SessionClosedException();

        List<OrderTicket> rounds = tickets.findBySession(sessionId);
        if (rounds.stream().anyMatch(t -> t.status().active())) throw new SessionHasActiveTicketsException();
        long total = rounds.stream().mapToLong(OrderTicket::billable).sum() + session.deliveryFee();

        List<Payment> paid = splitter.split(parts, total);
        TableSession closed = sessions.save(session.close(paid, total, closedBy, OffsetDateTime.now(clock)));
        events.sessionChanged(session.tableId());
        return closed;
    }
}
