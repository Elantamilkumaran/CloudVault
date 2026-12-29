package com.cloudvault.cost;

import com.cloudvault.common.exception.CostProtectionBlockedException;
import com.cloudvault.domain.enums.RequestClass;
import com.cloudvault.domain.enums.ResourceType;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

/**
 * Enforces the server-reserved maximum byte count while streaming uploads.
 * Frontend-reported sizes are never trusted.
 */
public class CountingLimitInputStream extends FilterInputStream {

    private final UUID connectionId;
    private final long maxAllowedBytes;
    private final long remainingSafeAllowance;
    private long bytesRead = 0L;

    public CountingLimitInputStream(InputStream in,
                                    UUID connectionId,
                                    long maxAllowedBytes,
                                    long remainingSafeAllowance) {
        super(in);
        this.connectionId = connectionId;
        this.maxAllowedBytes = maxAllowedBytes;
        this.remainingSafeAllowance = remainingSafeAllowance;
    }

    @Override
    public int read() throws IOException {
        int b = super.read();
        if (b != -1) {
            incrementAndVerify(1);
        }
        return b;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        int read = super.read(b, off, len);
        if (read > 0) {
            incrementAndVerify(read);
        }
        return read;
    }

    private void incrementAndVerify(int delta) {
        bytesRead += delta;
        if (bytesRead > maxAllowedBytes) {
            throw new CostProtectionBlockedException(
                    "STREAM_SIZE_EXCEEDED_RESERVATION",
                    "Actual upload stream size exceeded the server-reserved byte allowance (" + maxAllowedBytes + " bytes).",
                    connectionId,
                    ResourceType.STORAGE_BYTES,
                    RequestClass.STORAGE_TOTAL,
                    bytesRead,
                    remainingSafeAllowance
            );
        }
    }

    public long getBytesRead() {
        return bytesRead;
    }
}
