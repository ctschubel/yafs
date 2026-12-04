package com.yafs.classification.repository;

import java.util.function.BooleanSupplier;

public interface KafkaHandler {
    void run(BooleanSupplier active);
}
