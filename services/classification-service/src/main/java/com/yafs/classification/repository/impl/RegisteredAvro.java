package com.yafs.classification.repository.impl;

import com.yafs.classification.model.InvalidRawRecord;
import com.yafs.classification.repository.TransactionEventCodec;
import io.confluent.kafka.schemaregistry.ParsedSchema;
import io.confluent.kafka.schemaregistry.avro.AvroSchema;
import io.confluent.kafka.schemaregistry.client.SchemaRegistryClient;
import io.confluent.kafka.schemaregistry.client.rest.RestService;
import io.confluent.kafka.schemaregistry.client.rest.exceptions.RestClientException;
import io.confluent.kafka.serializers.KafkaAvroSerializer;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.apache.avro.Schema;
import org.apache.avro.io.BinaryDecoder;
import org.apache.avro.io.Decoder;
import org.apache.avro.io.DecoderFactory;
import org.apache.avro.specific.SpecificData;
import org.apache.avro.specific.SpecificDatumReader;
import org.apache.avro.specific.SpecificRecord;
import org.apache.avro.util.ClassSecurityValidator;
import org.apache.avro.util.Utf8;
import yafs.events.DeadLetterError;
import yafs.events.DeadLetterHeader;
import yafs.events.DeadLetterOriginal;
import yafs.events.DeadLetterRecord;
import yafs.events.DeadLetterSource;
import yafs.events.EnrichedTransaction;
import yafs.events.RawTransaction;

public final class RegisteredAvro implements TransactionEventCodec {
    private static final int HEADER_BYTES = 1 + Integer.BYTES;
    private static final int SCHEMA_NOT_FOUND = 40403;

    static {
        var contractTypes = ClassSecurityValidator.builder()
                .add(RawTransaction.class)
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

    private final SchemaRegistryClient registry;
    private final KafkaAvroSerializer serializer;

    public RegisteredAvro(SchemaRegistryClient registry, KafkaAvroSerializer serializer) {
        this.registry = registry;
        this.serializer = serializer;
    }

    public static RegisteredAvro open(String registryUrl) {
        var registry = new RawSchemaRegistry(new RestService(registryUrl));
        return new RegisteredAvro(registry, new KafkaAvroSerializer(registry,
                Map.of("schema.registry.url", registryUrl)));
    }

    @Override
    public RawTransaction decode(byte[] payload) {
        if (payload == null || payload.length <= HEADER_BYTES || payload[0] != 0) {
            throw invalidAvro();
        }
        int schemaId = ByteBuffer.wrap(payload, 1, Integer.BYTES).getInt();
        if (schemaId <= 0) {
            throw invalidAvro();
        }

        // Keep Registry I/O outside the decoder so only malformed input is routed to the DLQ.
        ParsedSchema schema = Retry.run(() -> getSchema(schemaId), RegisteredAvro::isTransient);
        Schema reader = RawTransaction.getClassSchema();
        if (!(schema instanceof AvroSchema avro)
                || !reader.getFullName().equals(avro.rawSchema().getFullName())) {
            throw invalidAvro();
        }
        return readRaw(payload, avro.rawSchema(), reader);
    }

    @Override
    public byte[] encode(String topic, SpecificRecord value) {
        return Retry.run(() -> serializer.serialize(topic, value), RegisteredAvro::isTransient);
    }

    @Override
    public void close() {
        serializer.close();
    }

    private ParsedSchema getSchema(int id) {
        try {
            return registry.getSchemaById(id);
        } catch (RestClientException failure) {
            if (failure.getStatus() == 404 && failure.getErrorCode() == SCHEMA_NOT_FOUND) {
                throw invalidAvro();
            }
            throw new RegistryFailure(failure);
        } catch (IOException failure) {
            throw new RegistryFailure(failure);
        }
    }

    private static RawTransaction readRaw(byte[] payload, Schema writer, Schema reader) {
        try {
            BinaryDecoder decoder = DecoderFactory.get().binaryDecoder(
                    payload, HEADER_BYTES, payload.length - HEADER_BYTES, null);
            RawTransaction raw = new StrictRawReader(writer, reader).read(null, decoder);
            if (!decoder.isEnd()) {
                throw invalidAvro();
            }
            return raw;
        } catch (IOException | RuntimeException failure) {
            throw invalidAvro();
        }
    }

    private static boolean isTransient(RuntimeException failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof IOException) {
                return true;
            }
            if (cause instanceof RestClientException rest) {
                int status = rest.getStatus();
                return status == 408 || status == 429 || status >= 500;
            }
        }
        return false;
    }

    private static InvalidRawRecord.Error invalidAvro() {
        return new InvalidRawRecord.Error(InvalidRawRecord.INVALID_AVRO);
    }

    private static final class StrictRawReader extends SpecificDatumReader<RawTransaction> {
        private static final SpecificData MODEL = new SpecificData(RawTransaction.class.getClassLoader());

        static {
            // Both optimized Avro paths bypass readString below.
            MODEL.setCustomCoders(false);
            MODEL.setFastReaderEnabled(false);
        }

        private final Utf8 utf8 = new Utf8();
        private final CharsetDecoder text = StandardCharsets.UTF_8.newDecoder();

        private StrictRawReader(Schema writer, Schema reader) {
            super(writer, reader, MODEL);
        }

        @Override
        protected Object readString(Object old, Schema expected, Decoder in) throws IOException {
            // The Utf8 overload preserves the bytes. CharsetDecoder reports malformed sequences by default.
            Utf8 input = in.readString(utf8);
            return text.decode(ByteBuffer.wrap(input.getBytes(), 0, input.getByteLength())).toString();
        }
    }

    private static final class RegistryFailure extends RuntimeException {
        private RegistryFailure(Exception cause) {
            super(cause);
        }
    }
}
