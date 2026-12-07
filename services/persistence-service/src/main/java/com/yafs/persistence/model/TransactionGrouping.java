package com.yafs.persistence.model;

/** Identifies the stored transaction field used to form reporting groups. */
public enum TransactionGrouping {
    /** The stored category ID. */
    CATEGORY,
    /** The stored normalized counterparty. */
    COUNTERPARTY,
    /** The stored purpose with surrounding whitespace removed. */
    PURPOSE
}
