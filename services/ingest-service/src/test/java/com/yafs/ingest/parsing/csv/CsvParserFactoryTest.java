package com.yafs.ingest.parsing.csv;

import com.yafs.ingest.parsing.CsvValidationException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CsvParserFactoryTest {
    private final DkbCsvParser dkb = new DkbCsvParser();
    private final VolksbankCsvParser volksbank = new VolksbankCsvParser();
    private final CsvParserFactory factory = new CsvParserFactory(dkb, volksbank);

    @Test
    void usesTheExplicitProfile() {
        assertSame(dkb, factory.getParser("dkb"));
        assertSame(volksbank, factory.getParser("voba"));
    }

    @Test
    void rejectsMissingOrUnknownProfiles() {
        assertThrows(CsvValidationException.class, () -> factory.getParser(null));
        assertThrows(CsvValidationException.class, () -> factory.getParser(""));
        assertThrows(CsvValidationException.class, () -> factory.getParser("unknown"));
    }
}
