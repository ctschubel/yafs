package com.yafs.classification.model;

public record KafkaTopics(String consumerGroup, String raw, String enriched, String deadLetter) {}
