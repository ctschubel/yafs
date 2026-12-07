package com.yafs.persistence.model;

/**
 * Selects an amount direction and a primary ordering for the cross-user booking list.
 *
 * @param flow which signed amounts to include
 * @param sortBy primary field before the full booking key tie-breaker
 * @param order direction of the primary field
 */
public record BookingListOptions(Flow flow, Field sortBy, Order order) {
    /** Selects all amounts, with the most recent bookings first. */
    public static final BookingListOptions DEFAULT = new BookingListOptions(Flow.ALL, Field.DATE, Order.DESC);

    /** Selects negative amounts, all amounts including zero, or positive amounts. */
    public enum Flow { EXPENSES, ALL, INCOME }

    /** Fields available for stable ordering of the cross-user list. */
    public enum Field { DATE, COUNTERPARTY, PURPOSE, CATEGORY, USER, ACCOUNT, AMOUNT }

    /** Direction applied to the primary field. */
    public enum Order { ASC, DESC }
}
