package com.yafs.persistence.repository.impl;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import org.apache.avro.io.BinaryDecoder;
import org.apache.avro.io.Decoder;
import org.apache.avro.util.Utf8;

/** Preserves Avro's binary decoding and rejects values outside the boolean wire encoding. */
final class StrictBooleanDecoder extends Decoder {
    private final BinaryDecoder input;

    /**
     * Wraps the binary decoder before Avro resolves the writer and reader schemas.
     *
     * @param input binary decoder positioned at the start of the Avro datum
     */
    StrictBooleanDecoder(BinaryDecoder input) {
        this.input = input;
    }

    /**
     * Reads one byte from the current binary decoder position.
     *
     * @return false for byte zero or true for byte one
     * @throws IOException if the boolean byte is missing or is neither zero nor one
     */
    @Override
    public boolean readBoolean() throws IOException {
        // BinaryDecoder.readBoolean treats every value other than one as false.
        int value = input.inputStream().read();
        if (value == -1) {
            throw new EOFException("Missing Avro boolean");
        }
        if (value > 1) {
            throw new IOException("Invalid Avro boolean");
        }
        return value == 1;
    }

    /** {@inheritDoc} */
    @Override
    public void readNull() throws IOException {
        input.readNull();
    }

    /** {@inheritDoc} */
    @Override
    public int readInt() throws IOException {
        return input.readInt();
    }

    /** {@inheritDoc} */
    @Override
    public long readLong() throws IOException {
        return input.readLong();
    }

    /** {@inheritDoc} */
    @Override
    public float readFloat() throws IOException {
        return input.readFloat();
    }

    /** {@inheritDoc} */
    @Override
    public double readDouble() throws IOException {
        return input.readDouble();
    }

    /** {@inheritDoc} */
    @Override
    public Utf8 readString(Utf8 reuse) throws IOException {
        return input.readString(reuse);
    }

    /** {@inheritDoc} */
    @Override
    public String readString() throws IOException {
        return input.readString();
    }

    /** {@inheritDoc} */
    @Override
    public void skipString() throws IOException {
        input.skipString();
    }

    /** {@inheritDoc} */
    @Override
    public ByteBuffer readBytes(ByteBuffer reuse) throws IOException {
        return input.readBytes(reuse);
    }

    /** {@inheritDoc} */
    @Override
    public void skipBytes() throws IOException {
        input.skipBytes();
    }

    /** {@inheritDoc} */
    @Override
    public void readFixed(byte[] bytes, int start, int length) throws IOException {
        input.readFixed(bytes, start, length);
    }

    /** {@inheritDoc} */
    @Override
    public void skipFixed(int length) throws IOException {
        input.skipFixed(length);
    }

    /** {@inheritDoc} */
    @Override
    public int readEnum() throws IOException {
        return input.readEnum();
    }

    /** {@inheritDoc} */
    @Override
    public long readArrayStart() throws IOException {
        return input.readArrayStart();
    }

    /** {@inheritDoc} */
    @Override
    public long arrayNext() throws IOException {
        return input.arrayNext();
    }

    /** {@inheritDoc} */
    @Override
    public long skipArray() throws IOException {
        return input.skipArray();
    }

    /** {@inheritDoc} */
    @Override
    public long readMapStart() throws IOException {
        return input.readMapStart();
    }

    /** {@inheritDoc} */
    @Override
    public long mapNext() throws IOException {
        return input.mapNext();
    }

    /** {@inheritDoc} */
    @Override
    public long skipMap() throws IOException {
        return input.skipMap();
    }

    /** {@inheritDoc} */
    @Override
    public int readIndex() throws IOException {
        return input.readIndex();
    }

    /** {@inheritDoc} */
    @Override
    public int remainingBytes() {
        return input.remainingBytes();
    }
}
