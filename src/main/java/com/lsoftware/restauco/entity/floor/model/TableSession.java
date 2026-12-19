package com.lsoftware.restauco.entity.floor.model;

import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * A bill: of a table, from its first order until it is paid; of a delivery (no table, adds the
 * delivery fee); or of a counter sale (no table, charged at once).
 */
public record TableSession(
        Long id,
        Long tableId,
        SessionStatus status,
        OffsetDateTime openedAt,
        OffsetDateTime closedAt,
        String closedBy,
        Long paymentMethodId,
        String paymentMethodName,
        Long total,
        List<Payment> payments,
        /** Whole pesos, added to the rounds when charging; 0 for tables. */
        long deliveryFee,
        SessionKind kind,
        /** Idempotency key given by the client that recorded a counter sale, or null. */
        String clientRef
) {
    public TableSession {
        payments = payments == null ? List.of() : List.copyOf(payments);
        if (kind == null) kind = tableId == null ? SessionKind.DELIVERY : SessionKind.TABLE;
    }

    public TableSession(Long id, Long tableId, SessionStatus status, OffsetDateTime openedAt, OffsetDateTime closedAt,
                        String closedBy, Long paymentMethodId, String paymentMethodName, Long total, List<Payment> payments) {
        this(id, tableId, status, openedAt, closedAt, closedBy, paymentMethodId, paymentMethodName, total, payments, 0);
    }

    public TableSession(Long id, Long tableId, SessionStatus status, OffsetDateTime openedAt, OffsetDateTime closedAt,
                        String closedBy, Long paymentMethodId, String paymentMethodName, Long total, List<Payment> payments,
                        long deliveryFee) {
        this(id, tableId, status, openedAt, closedAt, closedBy, paymentMethodId, paymentMethodName, total, payments,
                deliveryFee, null, null);
    }

    public static TableSession open(Long tableId, OffsetDateTime now) {
        return new TableSession(null, tableId, SessionStatus.OPEN, now, null, null, null, null, null, List.of(), 0,
                SessionKind.TABLE, null);
    }

    public static TableSession openDelivery(long fee, OffsetDateTime now) {
        return new TableSession(null, null, SessionStatus.OPEN, now, null, null, null, null, null, List.of(), fee,
                SessionKind.DELIVERY, null);
    }

    /** A counter sale: opened only to be charged in the same step. */
    public static TableSession openCounter(String clientRef, OffsetDateTime now) {
        return new TableSession(null, null, SessionStatus.OPEN, now, null, null, null, null, null, List.of(), 0,
                SessionKind.COUNTER, clientRef);
    }

    public boolean isOpen() {
        return status == SessionStatus.OPEN;
    }

    public boolean isDelivery() {
        return kind == SessionKind.DELIVERY;
    }

    public boolean isCounter() {
        return kind == SessionKind.COUNTER;
    }

    /**
     * Paid with one or more methods. The largest part is the main method; the name reads
     * "Tarjeta + Efectivo" so lists that show one method still tell the whole story.
     */
    public TableSession close(List<Payment> paidWith, long total, String closedBy, OffsetDateTime now) {
        Payment main = paidWith.stream().max(Comparator.comparingLong(Payment::amount)).orElseThrow();
        String summary = paidWith.stream().map(Payment::name).collect(Collectors.joining(" + "));
        return new TableSession(id, tableId, SessionStatus.CLOSED, openedAt, now, closedBy,
                main.methodId(), summary.length() > 40 ? main.name() : summary, total, paidWith, deliveryFee,
                kind, clientRef);
    }

    /** Nothing to charge: the only round was rejected. */
    public TableSession cancel(String closedBy, OffsetDateTime now) {
        return new TableSession(id, tableId, SessionStatus.CANCELLED, openedAt, now, closedBy, null, null, 0L,
                List.of(), deliveryFee, kind, clientRef);
    }
}
