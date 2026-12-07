package com.yafs.persistence.testsupport;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.KafkaContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

/** Provides isolated Kafka and Schema Registry containers for persistence tests. */
public final class KafkaTestContainers {
    /** Prevents instantiation of this container factory. */
    private KafkaTestContainers() {
    }

    /**
     * Configures a broker that requires tests to provision their topics explicitly.
     * @param network container network used by the broker and Schema Registry
     * @return the configured, unstarted Kafka container
     */
    public static KafkaContainer kafka(Network network) {
        return new KafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.5.0"))
                .withKraft()
                .withNetwork(network)
                .withNetworkAliases("kafka")
                .withListener(() -> "kafka:19092")
                .withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "false");
    }

    /**
     * Configures Schema Registry to start after Kafka and wait for its HTTP API.
     * @param network shared container network
     * @param kafka broker configured on that network by {@link #kafka(Network)}
     * @return the configured, unstarted Schema Registry container
     */
    public static GenericContainer<?> schemaRegistry(Network network, KafkaContainer kafka) {
        return new GenericContainer<>(DockerImageName.parse("confluentinc/cp-schema-registry:7.5.0"))
                .withNetwork(network)
                .withEnv("SCHEMA_REGISTRY_HOST_NAME", "registry")
                .withEnv("SCHEMA_REGISTRY_LISTENERS", "http://0.0.0.0:8081")
                .withEnv("SCHEMA_REGISTRY_KAFKASTORE_BOOTSTRAP_SERVERS", "PLAINTEXT://kafka:19092")
                .withExposedPorts(8081)
                .waitingFor(Wait.forHttp("/subjects"))
                .dependsOn(kafka);
    }
}
