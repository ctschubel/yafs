package com.yafs.classification.repository;

import org.apache.avro.specific.SpecificRecord;
import yafs.events.RawTransaction;

/** Decodes raw Kafka payloads and encodes Avro events for publication. */
public interface TransactionEventCodec extends AutoCloseable {
    /**
     * Decodes a raw booking from the input payload.
     *
     * @param payload serialized raw event as received from Kafka
     * @return the input booking decoded with the current reader schema
     * @throws com.yafs.classification.model.InvalidRawRecord.Error if the payload is permanently
     *         unreadable
     */
    RawTransaction decode(byte[] payload);

    /**
     * Encodes an outbound event for its destination topic.
     *
     * @param topic destination topic used to resolve the writer schema subject
     * @param value Avro event to serialize
     * @return the serialized payload
     */
    byte[] encode(String topic, SpecificRecord value);

    /** Releases the codec's serialization resources. */
    @Override
    void close();
}
