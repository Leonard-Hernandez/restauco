package com.lsoftware.restauco.usecase.counter;

import com.lsoftware.restauco.entity.floor.gateway.SessionGateway;
import com.lsoftware.restauco.entity.floor.model.Payment;
import com.lsoftware.restauco.entity.floor.model.TableSession;
import com.lsoftware.restauco.entity.menu.gateway.DishGateway;
import com.lsoftware.restauco.entity.menu.model.Dish;
import com.lsoftware.restauco.entity.order.exception.InvalidOrderException;
import com.lsoftware.restauco.entity.order.gateway.OrderEventGateway;
import com.lsoftware.restauco.entity.order.gateway.TicketGateway;
import com.lsoftware.restauco.entity.order.model.OrderTicket;
import com.lsoftware.restauco.entity.order.model.TicketItem;
import com.lsoftware.restauco.usecase.counter.dto.CounterSale;
import com.lsoftware.restauco.usecase.floor.CloseSessionUseCase.PaymentPart;
import com.lsoftware.restauco.usecase.floor.PaymentSplitter;
import com.lsoftware.restauco.usecase.order.OrderPricer;
import com.lsoftware.restauco.usecase.order.dto.OrderLine;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Sells over the counter and charges at once, e.g. when the owner reports a sale from WhatsApp.
 * Every product must exist on the menu and be on sale; names and prices come from the menu, never
 * from the caller. Nothing is recorded unless the whole sale is valid.
 */
@Component
@RequiredArgsConstructor
public class RecordCounterSaleUseCase {

    static final int MAX_CLIENT_REF = 64;

    private final SessionGateway sessions;
    private final TicketGateway tickets;
    private final DishGateway dishes;
    private final OrderPricer pricer;
    private final PaymentSplitter splitter;
    private final OrderEventGateway events;
    private final Clock clock;

    /** clientRef: optional idempotency key; the same key returns the sale already recorded. */
    @Transactional
    public CounterSale execute(List<OrderLine> lines, List<PaymentPart> parts, String clientRef, String sellerSub) {
        String ref = clientRef == null || clientRef.isBlank() ? null : clientRef.strip();
        if (ref != null && ref.length() > MAX_CLIENT_REF) {
            throw new InvalidOrderException("INVALID_CLIENT_REF", "clientRef can have up to " + MAX_CLIENT_REF + " characters");
        }
        if (ref != null) {
            Optional<TableSession> recorded = sessions.findByClientRef(ref);
            if (recorded.isPresent()) {
                TableSession session = recorded.get();
                OrderTicket ticket = tickets.findBySession(session.id()).stream().findFirst().orElse(null);
                return new CounterSale(session, ticket, true);
            }
        }

        requireKnownProducts(lines);
        List<TicketItem> items = pricer.price(lines);
        long total = items.stream().mapToLong(TicketItem::lineTotal).sum();
        List<Payment> paid = splitter.split(parts, total);

        OffsetDateTime now = OffsetDateTime.now(clock);
        TableSession session = sessions.save(TableSession.openCounter(ref, now).close(paid, total, sellerSub, now));
        OrderTicket ticket = tickets.save(OrderTicket.forCounter(session.id(), sellerSub, items, now));
        events.ticketChanged(ticket);
        return new CounterSale(session, ticket);
    }

    /** The pricer only says "a dish is not available"; a caller resolving names needs the exact id. */
    private void requireKnownProducts(List<OrderLine> lines) {
        if (lines == null || lines.isEmpty()) return;
        List<Long> ids = lines.stream().map(OrderLine::dishId).filter(Objects::nonNull).distinct().toList();
        Set<Long> known = dishes.findAllById(ids).stream().map(Dish::id).collect(Collectors.toSet());
        for (OrderLine line : lines) {
            if (line.dishId() == null) throw new InvalidOrderException("UNKNOWN_PRODUCT", "Every line needs a product id");
            if (!known.contains(line.dishId())) {
                throw new InvalidOrderException("UNKNOWN_PRODUCT", "Unknown product id " + line.dishId());
            }
        }
    }
}
