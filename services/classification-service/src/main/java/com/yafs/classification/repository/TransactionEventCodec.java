package com.yafs.classification.repository;

import org.apache.avro.specific.SpecificRecord;
import yafs.events.RawTransaction;

public interface TransactionEventCodec extends AutoCloseable {
    RawTransaction decode(byte[] payload);

    byte[] encode(String topic, SpecificRecord value);

    @Override
    void close();
}
