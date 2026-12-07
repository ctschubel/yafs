package com.yafs.ingest.parsing.csv;

import com.yafs.ingest.domain.model.Transaction;
import com.yafs.ingest.parsing.CsvValidationException;
import com.yafs.ingest.parsing.TransactionParser;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Handles CSV records, validation, and account consistency shared by the bank profiles. */
public abstract class AbstractCsvParser implements TransactionParser {
    private static final CSVFormat FORMAT = CSVFormat.DEFAULT.builder()
            .setDelimiter(';')
            .setIgnoreEmptyLines(false)
            .build();
    private static final Pattern AMOUNT = Pattern.compile("[+-]?(?:[0-9]+|[0-9]{1,3}(?:\\.[0-9]{3})+)(?:,[0-9]{1,2})?");
    private static final Pattern IBAN = Pattern.compile("[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}");

    /** @return the column names that every header for the profile must contain */
    protected abstract List<String> requiredColumns();

    /**
     * Finds the header and reads any account declaration preceding it.
     *
     * @param rows the CSV records in file order
     * @return the header position and any account declared in the preamble
     * @throws CsvValidationException if the header is missing or the preamble is invalid
     */
    protected abstract ExportHeader findHeader(List<CsvRow> rows);

    /**
     * Maps a booking using the account supplied for the export or declared in the record.
     *
     * @param row the booking record
     * @param columns the validated header column positions
     * @param exportIban the account from the preamble, or null if the account is declared in the record
     * @return the validated transaction
     * @throws CsvValidationException if a required booking value is missing or invalid
     */
    protected abstract Transaction parseBooking(CsvRow row, Map<String, Integer> columns, String exportIban);

    /**
     * Checks whether a record is a profile-specific information row.
     *
     * @param row the candidate record
     * @param columns the validated header column positions
     * @return whether the record should count as ignored instead of producing a transaction
     */
    protected boolean isInformationRow(CsvRow row, Map<String, Integer> columns) {
        return false;
    }

    /** {@inheritDoc} */
    @Override
    public ParsedImport parse(String csvContent) {
        if (csvContent == null || csvContent.isBlank()) {
            throw new CsvValidationException("CSV content is empty.");
        }
        String content = csvContent.startsWith("\uFEFF") ? csvContent.substring(1) : csvContent;
        List<CsvRow> rows = readRows(content);
        ExportHeader header = findHeader(rows);
        CsvRow headerRow = rows.get(header.index());
        Map<String, Integer> columns = headerColumns(headerRow);
        List<Transaction> transactions = new ArrayList<>();
        String accountIban = header.accountIban();
        int ignored = 0;

        for (CsvRow row : rows.subList(header.index() + 1, rows.size())) {
            if (row.original().isBlank()) {
                continue;
            }
            if (row.record().size() != headerRow.record().size()) {
                throw row.error("CSV row has a different number of fields than its header.");
            }
            if (isInformationRow(row, columns)) {
                ignored++;
                continue;
            }

            Transaction transaction = parseBooking(row, columns, header.accountIban());
            if (accountIban != null && !accountIban.equals(transaction.accountIban())) {
                throw row.error("CSV contains more than one export account.");
            }
            accountIban = transaction.accountIban();
            transactions.add(transaction);
        }
        if (transactions.isEmpty()) {
            throw new CsvValidationException("CSV contains no bookings.");
        }
        return new ParsedImport(transactions, ignored);
    }

    private List<CsvRow> readRows(String content) {
        try (CSVParser parser = CSVParser.parse(content, FORMAT)) {
            List<CSVRecord> records;
            try {
                records = parser.getRecords();
            } catch (UncheckedIOException e) {
                throw new CsvValidationException((int) Math.max(1, parser.getCurrentLineNumber()),
                        "Malformed CSV record.");
            }

            List<CsvRow> rows = new ArrayList<>(records.size());
            int line = 1;
            for (int i = 0; i < records.size(); i++) {
                CSVRecord record = records.get(i);
                int start = Math.toIntExact(record.getCharacterPosition());
                int end = i + 1 < records.size()
                        ? Math.toIntExact(records.get(i + 1).getCharacterPosition()) : content.length();
                int dataEnd = end;
                if (dataEnd > start && content.charAt(dataEnd - 1) == '\n') {
                    dataEnd--;
                }
                if (dataEnd > start && content.charAt(dataEnd - 1) == '\r') {
                    dataEnd--;
                }
                rows.add(new CsvRow(record, content.substring(start, dataEnd), line));
                for (int p = start; p < end; p++) {
                    char character = content.charAt(p);
                    if (character == '\n' || (character == '\r'
                            && (p + 1 == end || content.charAt(p + 1) != '\n'))) {
                        line++;
                    }
                }
            }
            return rows;
        } catch (IOException e) {
            throw new CsvValidationException("CSV could not be read.");
        }
    }

    private Map<String, Integer> headerColumns(CsvRow header) {
        Map<String, Integer> columns = new HashMap<>();
        for (int i = 0; i < header.record().size(); i++) {
            String name = header.record().get(i).strip();
            if (name.isEmpty() || columns.putIfAbsent(name, i) != null) {
                throw header.error("CSV header contains an empty or duplicate column.");
            }
        }
        List<String> missing = requiredColumns().stream().filter(name -> !columns.containsKey(name)).toList();
        if (!missing.isEmpty()) {
            throw header.error("Missing required columns: " + String.join(", ", missing) + ".");
        }
        return columns;
    }

    protected static LocalDate bookingDate(CsvRow row, String value, DateTimeFormatter formatter) {
        try {
            return LocalDate.parse(value.strip(), formatter);
        } catch (DateTimeParseException e) {
            throw row.error("Invalid booking date.");
        }
    }

    protected static BigDecimal amount(CsvRow row, String value) {
        String amount = value.strip();
        if (!AMOUNT.matcher(amount).matches()) {
            throw row.error("Missing or invalid booking amount.");
        }
        return new BigDecimal(amount.replace(".", "").replace(',', '.'));
    }

    /**
     * Normalizes an account IBAN from a CSV record.
     *
     * @param row the record that declares the account
     * @param value the IBAN field
     * @return the uppercase IBAN without whitespace
     * @throws CsvValidationException if the IBAN is missing or malformed
     */
    protected static String accountIban(CsvRow row, String value) {
        String normalized = value.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
        if (!IBAN.matcher(normalized).matches() || (normalized.startsWith("DE")
                && !normalized.matches("DE[0-9]{20}"))) {
            throw row.error("Missing or invalid export account IBAN.");
        }
        return normalized;
    }

    protected static String optionalText(String value) {
        return value.isBlank() ? null : value.strip();
    }

    protected static String recordId(CsvRow row) {
        try {
            byte[] bytes = row.original().getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime.", e);
        }
    }

    protected record ExportHeader(int index, String accountIban) {}

    protected record CsvRow(CSVRecord record, String original, int line) {
        String value(Map<String, Integer> columns, String name) {
            Integer index = columns.get(name);
            return index == null ? "" : record.get(index);
        }

        CsvValidationException error(String message) {
            return new CsvValidationException(line, message);
        }
    }
}
