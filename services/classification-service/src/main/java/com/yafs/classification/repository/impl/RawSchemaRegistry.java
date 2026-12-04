package com.yafs.classification.repository.impl;

import com.yafs.classification.model.InvalidRawRecord;
import io.confluent.kafka.schemaregistry.ParsedSchema;
import io.confluent.kafka.schemaregistry.avro.AvroSchema;
import io.confluent.kafka.schemaregistry.client.CachedSchemaRegistryClient;
import io.confluent.kafka.schemaregistry.client.SchemaRegistryClientConfig;
import io.confluent.kafka.schemaregistry.client.rest.RestService;
import io.confluent.kafka.schemaregistry.client.rest.entities.Schema;
import io.confluent.kafka.schemaregistry.client.rest.entities.SchemaString;
import io.confluent.kafka.schemaregistry.client.rest.exceptions.RestClientException;
import java.io.IOException;
import java.util.Map;

public final class RawSchemaRegistry extends CachedSchemaRegistryClient {
    private final RestService rest;

    public RawSchemaRegistry(RestService rest) {
        super(rest, 1000, Map.of(
                SchemaRegistryClientConfig.HTTP_CONNECT_TIMEOUT_MS, 2000,
                SchemaRegistryClientConfig.HTTP_READ_TIMEOUT_MS, 2000));
        this.rest = rest;
    }

    @Override
    protected ParsedSchema getSchemaByIdFromRegistry(int id, String subject) throws IOException, RestClientException {
        // Check the Registry metadata before asking the Avro-only client to parse the schema.
        SchemaString stored = rest.getId(id, subject);
        if (stored.getSchemaType() != null && !AvroSchema.TYPE.equals(stored.getSchemaType())) {
            throw new InvalidRawRecord.Error(InvalidRawRecord.INVALID_AVRO);
        }
        return parseSchema(new Schema(null, null, null, stored))
                .orElseThrow(() -> new IOException("Unable to read the Avro schema returned by Registry"));
    }
}
