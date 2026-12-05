package com.lsoftware.restauco.usecase.counter.dto;

import com.lsoftware.restauco.entity.floor.model.TableSession;
import com.lsoftware.restauco.entity.order.model.OrderTicket;

/** A counter sale: its bill and its only ticket. replayed: returned for a retried call, not recorded again. */
public record CounterSale(TableSession session, OrderTicket ticket, boolean replayed) {

    public CounterSale(TableSession session, OrderTicket ticket) {
        this(session, ticket, false);
    }
}
