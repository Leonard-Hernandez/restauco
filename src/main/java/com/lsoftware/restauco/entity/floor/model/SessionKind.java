package com.lsoftware.restauco.entity.floor.model;

/** What a bill is for. */
public enum SessionKind {
    /** A dining table, from its first round until it is paid. */
    TABLE,
    /** An order from the website, charged with its delivery fee. */
    DELIVERY,
    /** Sold over the counter and charged at once (e.g. registered from WhatsApp). */
    COUNTER
}
