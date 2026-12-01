package com.yafs.ingest.parsing;

public class CsvValidationException extends RuntimeException {
    private final Integer line;

    public CsvValidationException(String message) {
        this(null, message);
    }

    public CsvValidationException(Integer line, String message) {
        super(message);
        this.line = line;
    }

    public Integer line() {
        return line;
    }
}
