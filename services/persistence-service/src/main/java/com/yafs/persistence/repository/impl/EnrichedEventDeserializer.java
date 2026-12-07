package com.yafs.persistence.repository.impl;

import static com.yafs.persistence.repository.impl.InvalidEnrichedRecord.Reason.INVALID_AVRO;

import io.confluent.kafka.schemaregistry.ParsedSchema;
import io.confluent.kafka.schemaregistry.avro.AvroSchema;
import io.confluent.kafka.schemaregistry.client.CachedSchemaRegistryClient;
import io.confluent.kafka.schemaregistry.client.rest.exceptions.RestClientException;
import io.confluent.kafka.serializers.KafkaAvroDeserializer;
import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.apache.avro.Schema;
import org.apache.avro.io.BinaryDecoder;
import org.apache.avro.io.Decoder;
import org.apache.avro.io.DatumReader;
import org.apache.avro.specific.SpecificData;
import org.apache.avro.specific.SpecificDatumReader;
import org.apache.avro.util.ClassSecurityValidator;
import org.apache.avro.util.Utf8;
import org.apache.kafka.common.errors.SerializationException;
import org.apache.kafka.common.header.Headers;
import yafs.events.DeadLetterError;
import yafs.events.DeadLetterHeader;
import yafs.events.DeadLetterOriginal;
import yafs.events.DeadLetterRecord;
import yafs.events.DeadLetterSource;
import yafs.events.EnrichedTransaction;

/** Decodes Confluent-framed bookings while the Kafka record retains its original bytes. */
public final class EnrichedEventDeserializer extends KafkaAvroDeserializer {
    private static final Schema READER_SCHEMA = EnrichedTransaction.getClassSchema();
    private static final int FRAME_HEADER_BYTES = 1 + Integer.BYTES;

    static {
        var contractTypes = ClassSecurityValidator.builder()
                .add(EnrichedTransaction.class)
                .add(DeadLetterRecord.class)
                .add(DeadLetterOriginal.class)
                .add(DeadLetterHeader.class)
                .add(DeadLetterSource.class)
                .add(DeadLetterError.class)
                .build();
        ClassSecurityValidator.setGlobal(
                ClassSecurityValidator.composite(ClassSecurityValidator.getGlobal(), contractTypes));
    }

    /**
     * Configures Confluent deserialization and a cached client for the schema registry.
     *
     * @param registryUrl URL of the schema registry
     * @param configuration deserializer and registry client settings, including connection timeouts
     */
    public EnrichedEventDeserializer(String registryUrl, Map<String, ?> configuration) {
        super(new EnrichedSchemaRegistry(registryUrl, configuration), configuration);
    }

    /**
     * Decodes exactly one booking using the current reader schema, including defaults for legacy fields.
     *
     * @param topic source Kafka topic
     * @param headers original Kafka headers
     * @param payload original Kafka value including the Confluent frame
     * @return the decoded booking event
     * @throws InvalidEnrichedRecord for malformed or unresolvable booking data
     * @throws IllegalStateException if the registry could not establish whether the schema is valid
     */
    public EnrichedTransaction read(String topic, Headers headers, byte[] payload) {
        if (payload == null || payload.length <= FRAME_HEADER_BYTES || payload[0] != 0
                || ByteBuffer.wrap(payload, 1, Integer.BYTES).getInt() <= 0) {
            throw new InvalidEnrichedRecord(INVALID_AVRO);
        }
        try {
            return (EnrichedTransaction) deserialize(topic, headers, payload, READER_SCHEMA);
        } catch (SerializationException unreadable) {
            // Registry lookup failures have already been classified before Confluent enters Avro decoding.
            throw new InvalidEnrichedRecord(INVALID_AVRO);
        }
    }

    /**
     * Provides the reader used by Confluent after it resolves the writer schema.
     *
     * @param writer schema registered by the producer
     * @param reader current schema used for the projection
     * @return an Avro reader that rejects malformed UTF-8 and trailing bytes
     */
    @Override
    protected DatumReader<?> getDatumReader(Schema writer, Schema reader) {
        return new StrictEnrichedReader(writer, reader);
    }

    /** Preserves the distinction between an unknown schema ID and a registry failure. */
    private static final class EnrichedSchemaRegistry extends CachedSchemaRegistryClient {
        private static final int SCHEMA_NOT_FOUND = 40403;

        /**
         * Creates the registry client used during deserialization.
         *
         * @param url registry base URL
         * @param configuration registry client settings
         */
        private EnrichedSchemaRegistry(String url, Map<String, ?> configuration) {
            super(url, 1000, configuration);
        }

        /**
         * Resolves the writer schema and verifies that it identifies an EnrichedTransaction.
         *
         * @param subject Confluent subject used for the lookup
         * @param id schema ID from the Kafka payload
         * @return the writer schema for an EnrichedTransaction
         * @throws InvalidEnrichedRecord if the schema ID is unknown or identifies a different event
         * @throws IllegalStateException if the lookup could not establish the schema's validity
         */
        @Override
        public ParsedSchema getSchemaBySubjectAndId(String subject, int id) {
            ParsedSchema schema;
            try {
                schema = super.getSchemaBySubjectAndId(subject, id);
            } catch (RestClientException failure) {
                if (failure.getStatus() == 404 && failure.getErrorCode() == SCHEMA_NOT_FOUND) {
                    throw new InvalidEnrichedRecord(INVALID_AVRO);
                }
                throw new IllegalStateException("Schema Registry lookup failed (HTTP " + failure.getStatus() + ")",
                        failure);
            } catch (IOException failure) {
                throw new IllegalStateException("Schema Registry could not be reached", failure);
            }
            if (!(schema instanceof AvroSchema avro)
                    || !READER_SCHEMA.getFullName().equals(avro.rawSchema().getFullName())) {
                throw new InvalidEnrichedRecord(INVALID_AVRO);
            }
            return schema;
        }
    }

    /** Checks boolean and character encodings and requires the payload to end after the booking. */
    private static final class StrictEnrichedReader extends SpecificDatumReader<EnrichedTransaction> {
        private static final SpecificData MODEL = new SpecificData(EnrichedTransaction.class.getClassLoader());

        static {
            // Both optimized Avro paths bypass readString.
            MODEL.setCustomCoders(false);
            MODEL.setFastReaderEnabled(false);
        }

        /**
         * Creates a reader with the original writer schema and the current booking schema.
         *
         * @param writer schema used to write the event
         * @param reader schema of the booking event used by this service
         */
        private StrictEnrichedReader(Schema writer, Schema reader) {
            super(writer, reader, MODEL);
        }

        /**
         * Reads one projected booking and requires the binary decoder to be exhausted.
         *
         * @param reuse optional reusable record
         * @param input decoder supplied by Confluent
         * @return the decoded booking
         * @throws IOException if the payload is malformed or has trailing bytes
         */
        @Override
        public EnrichedTransaction read(EnrichedTransaction reuse, Decoder input) throws IOException {
            BinaryDecoder binary = (BinaryDecoder) input;
            EnrichedTransaction value = super.read(reuse, new StrictBooleanDecoder(binary));
            if (!binary.isEnd()) {
                throw new EOFException("Trailing bytes after the EnrichedTransaction");
            }
            return value;
        }

        /**
         * Decodes a string directly from its Avro bytes using strict UTF-8.
         *
         * @param previous previously decoded value, if available
         * @param expected reader schema of the string
         * @param input decoder supplying the string bytes
         * @return the decoded string
         * @throws IOException for incomplete data or invalid UTF-8
         */
        @Override
        protected Object readString(Object previous, Schema expected, Decoder input) throws IOException {
            Utf8 bytes = input.readString(null);
            return StandardCharsets.UTF_8.newDecoder()
                    .decode(ByteBuffer.wrap(bytes.getBytes(), 0, bytes.getByteLength())).toString();
        }
    }
}
