package com.lsoftware.restauco.entity.floor;

import com.lsoftware.restauco.entity.floor.model.Payment;
import com.lsoftware.restauco.entity.floor.model.SessionKind;
import com.lsoftware.restauco.entity.floor.model.SessionStatus;
import com.lsoftware.restauco.entity.floor.model.TableSession;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TableSessionTest {

    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-05T18:00:00Z");

    @Test
    void tablesAndDeliveriesKeepTheirKind() {
        assertThat(TableSession.open(7L, NOW).kind()).isEqualTo(SessionKind.TABLE);
        assertThat(TableSession.openDelivery(5000, NOW).isDelivery()).isTrue();
        // Bills built without a kind (older callers) are still told apart by their table
        assertThat(new TableSession(1L, null, SessionStatus.OPEN, NOW, null, null, null, null, null, null).isDelivery()).isTrue();
        assertThat(new TableSession(1L, 7L, SessionStatus.OPEN, NOW, null, null, null, null, null, null).kind())
                .isEqualTo(SessionKind.TABLE);
    }

    @Test
    void aCounterSaleHasNoTableButIsNotADelivery() {
        TableSession sale = TableSession.openCounter("wa-1", NOW);

        assertThat(sale.tableId()).isNull();
        assertThat(sale.isCounter()).isTrue();
        assertThat(sale.isDelivery()).isFalse();
    }

    @Test
    void chargingAndCancellingKeepKindAndClientRef() {
        TableSession closed = TableSession.openCounter("wa-1", NOW)
                .close(List.of(new Payment(1L, "Efectivo", 3000)), 3000, "sub", NOW);
        TableSession cancelled = closed.cancel("sub", NOW);

        assertThat(closed.kind()).isEqualTo(SessionKind.COUNTER);
        assertThat(closed.clientRef()).isEqualTo("wa-1");
        assertThat(cancelled.kind()).isEqualTo(SessionKind.COUNTER);
        assertThat(cancelled.clientRef()).isEqualTo("wa-1");
        assertThat(cancelled.total()).isZero();
    }
}
