package com.cloudvault.storage.provider;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.List;

public final class StorageProviderModels {

    private StorageProviderModels() {}

    public record ConnectionTestResult(
            boolean reachable,
            String message,
            int requestsExecuted
    ) {}

    public record ObjectSummary(
            String objectKey,
            long sizeBytes,
            String eTag,
            Instant lastModified
    ) {}

    public record BucketInventoryResult(
            long objectCount,
            long totalBytes,
            int listRequestsExecuted,
            List<ObjectSummary> objects
    ) {}

    public record ListObjectsResult(
            List<ObjectSummary> objects,
            List<String> commonPrefixes,
            String nextContinuationToken,
            boolean truncated
    ) {}

    public record UploadObjectResult(
            String objectKey,
            String eTag,
            long bytesUploaded
    ) {}

    public record ObjectMetadata(
            String objectKey,
            long contentLength,
            String contentType,
            String eTag,
            Instant lastModified
    ) {}

    public record CopyObjectResult(
            String destinationKey,
            String eTag
    ) {}

    public record MultipartPartResult(
            int partNumber,
            String eTag,
            long bytesUploaded
    ) {}

    public record ProviderUsageReport(
            boolean supported,
            Long reportedStorageBytes,
            Long reportedBandwidthBytes,
            Instant reportedAt,
            String notes
    ) {}

    public record DownloadedObject(
            InputStream inputStream,
            long contentLength,
            long totalObjectSize,
            String contentType,
            String eTag,
            Instant lastModified,
            boolean partialContent,
            long rangeStart,
            long rangeEnd
    ) implements Closeable {
        @Override
        public void close() throws IOException {
            if (inputStream != null) {
                inputStream.close();
            }
        }
    }
}
