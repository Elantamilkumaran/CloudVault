package com.cloudvault.storage.provider;

import com.cloudvault.storage.provider.StorageProviderModels.BucketInventoryResult;
import com.cloudvault.storage.provider.StorageProviderModels.ConnectionTestResult;
import com.cloudvault.storage.provider.StorageProviderModels.CopyObjectResult;
import com.cloudvault.storage.provider.StorageProviderModels.DownloadedObject;
import com.cloudvault.storage.provider.StorageProviderModels.ListObjectsResult;
import com.cloudvault.storage.provider.StorageProviderModels.MultipartPartResult;
import com.cloudvault.storage.provider.StorageProviderModels.ObjectMetadata;
import com.cloudvault.storage.provider.StorageProviderModels.ObjectSummary;
import com.cloudvault.storage.provider.StorageProviderModels.ProviderUsageReport;
import com.cloudvault.storage.provider.StorageProviderModels.UploadObjectResult;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.retry.RetryPolicy;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.AbortMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CompleteMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CompletedMultipartUpload;
import software.amazon.awssdk.services.s3.model.CompletedPart;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Object;
import software.amazon.awssdk.services.s3.model.UploadPartRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Shared S3-compatible provider adapter built on AWS SDK v2 with blind SDK retries disabled
 * so every request attempt is explicitly metered by CostProtectionService.
 */
public abstract class AbstractS3CompatibleStorageProvider implements StorageProvider {

    protected S3Client buildClient(ProviderCredentials credentials) {
        return S3Client.builder()
                .endpointOverride(URI.create(credentials.endpoint()))
                .region(Region.of(credentials.region()))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(credentials.accessKeyId(), credentials.secretAccessKey())
                ))
                .serviceConfiguration(S3Configuration.builder()
                        .pathStyleAccessEnabled(usePathStyleAccess())
                        .checksumValidationEnabled(true)
                        .build())
                .overrideConfiguration(ClientOverrideConfiguration.builder()
                        .retryPolicy(RetryPolicy.none())
                        .apiCallTimeout(Duration.ofSeconds(60))
                        .build())
                .httpClientBuilder(UrlConnectionHttpClient.builder())
                .build();
    }

    protected S3Presigner buildPresigner(ProviderCredentials credentials) {
        return S3Presigner.builder()
                .endpointOverride(URI.create(credentials.endpoint()))
                .region(Region.of(credentials.region()))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(credentials.accessKeyId(), credentials.secretAccessKey())
                ))
                .serviceConfiguration(S3Configuration.builder()
                        .pathStyleAccessEnabled(usePathStyleAccess())
                        .build())
                .build();
    }

    protected boolean usePathStyleAccess() {
        return true;
    }

    @Override
    public ConnectionTestResult testConnection(ProviderCredentials credentials) {
        try (S3Client client = buildClient(credentials)) {
            try {
                client.headBucket(HeadBucketRequest.builder()
                        .bucket(credentials.bucketName())
                        .build());
                return new ConnectionTestResult(true, "Connected to bucket " + credentials.bucketName(), 1);
            } catch (S3Exception headEx) {
                if (headEx.statusCode() == 403) {
                    // Bucket-restricted keys (e.g. Backblaze B2 without listBuckets) can fail HeadBucket with 403
                    // while allowing ListObjectsV2 on the scoped bucket.
                    client.listObjectsV2(ListObjectsV2Request.builder()
                            .bucket(credentials.bucketName())
                            .maxKeys(1)
                            .build());
                    return new ConnectionTestResult(true, "Connected to bucket " + credentials.bucketName(), 2);
                }
                throw headEx;
            }
        } catch (S3Exception ex) {
            String awsCode = ex.awsErrorDetails() != null && ex.awsErrorDetails().errorCode() != null
                    ? ex.awsErrorDetails().errorCode()
                    : "HTTP_" + ex.statusCode();
            String awsMsg = ex.awsErrorDetails() != null && ex.awsErrorDetails().errorMessage() != null
                    ? ex.awsErrorDetails().errorMessage()
                    : "Provider rejected bucket access.";
            return new ConnectionTestResult(false, "Provider error (" + awsCode + "): " + awsMsg, 1);
        } catch (SdkClientException ex) {
            return new ConnectionTestResult(false, "Network/endpoint error: " + ex.getMessage(), 1);
        }
    }

    @Override
    public BucketInventoryResult inventoryBucket(ProviderCredentials credentials) {
        List<ObjectSummary> allObjects = new ArrayList<>();
        long totalBytes = 0L;
        int requests = 0;
        String token = null;

        try (S3Client client = buildClient(credentials)) {
            do {
                ListObjectsV2Response response = client.listObjectsV2(ListObjectsV2Request.builder()
                        .bucket(credentials.bucketName())
                        .continuationToken(token)
                        .maxKeys(1000)
                        .build());
                requests++;
                for (S3Object obj : response.contents()) {
                    long size = obj.size() != null ? obj.size() : 0L;
                    totalBytes += size;
                    allObjects.add(new ObjectSummary(obj.key(), size, obj.eTag(), obj.lastModified()));
                }
                token = Boolean.TRUE.equals(response.isTruncated()) ? response.nextContinuationToken() : null;
            } while (token != null);
        }

        return new BucketInventoryResult(allObjects.size(), totalBytes, requests, allObjects);
    }

    @Override
    public ListObjectsResult listObjects(ProviderCredentials credentials, String prefix, String continuationToken, int maxKeys) {
        try (S3Client client = buildClient(credentials)) {
            ListObjectsV2Response response = client.listObjectsV2(ListObjectsV2Request.builder()
                    .bucket(credentials.bucketName())
                    .prefix(prefix != null ? prefix : "")
                    .delimiter("/")
                    .continuationToken(continuationToken)
                    .maxKeys(Math.min(Math.max(1, maxKeys), 1000))
                    .build());

            List<ObjectSummary> objects = response.contents().stream()
                    .map(o -> new ObjectSummary(o.key(), o.size() != null ? o.size() : 0L, o.eTag(), o.lastModified()))
                    .toList();
            List<String> prefixes = response.commonPrefixes().stream()
                    .map(cp -> cp.prefix())
                    .toList();

            return new ListObjectsResult(
                    objects,
                    prefixes,
                    response.nextContinuationToken(),
                    Boolean.TRUE.equals(response.isTruncated())
            );
        }
    }

    @Override
    public UploadObjectResult putObject(ProviderCredentials credentials,
                                        String key,
                                        InputStream inputStream,
                                        long contentLength,
                                        String contentType) {
        try (S3Client client = buildClient(credentials)) {
            var response = client.putObject(
                    PutObjectRequest.builder()
                            .bucket(credentials.bucketName())
                            .key(key)
                            .contentLength(contentLength)
                            .contentType(contentType != null ? contentType : "application/octet-stream")
                            .build(),
                    RequestBody.fromInputStream(inputStream, contentLength)
            );
            return new UploadObjectResult(key, response.eTag(), contentLength);
        }
    }

    @Override
    public DownloadedObject getObjectStream(ProviderCredentials credentials, String key, Long rangeStart, Long rangeEnd) {
        S3Client client = buildClient(credentials);
        try {
            GetObjectRequest.Builder builder = GetObjectRequest.builder()
                    .bucket(credentials.bucketName())
                    .key(key);
            boolean partial = rangeStart != null && rangeEnd != null;
            if (partial) {
                builder.range("bytes=" + rangeStart + "-" + rangeEnd);
            }
            ResponseInputStream<GetObjectResponse> responseStream = client.getObject(builder.build());
            GetObjectResponse meta = responseStream.response();
            long contentLength = meta.contentLength() != null ? meta.contentLength() : 0L;
            long totalSize = parseTotalSize(meta.contentRange(), contentLength);

            InputStream wrapped = new java.io.FilterInputStream(responseStream) {
                @Override
                public void close() throws java.io.IOException {
                    try {
                        super.close();
                    } finally {
                        client.close();
                    }
                }
            };

            return new DownloadedObject(
                    wrapped,
                    contentLength,
                    totalSize,
                    meta.contentType(),
                    meta.eTag(),
                    meta.lastModified(),
                    partial,
                    rangeStart != null ? rangeStart : 0L,
                    rangeEnd != null ? rangeEnd : Math.max(0L, contentLength - 1)
            );
        } catch (RuntimeException ex) {
            client.close();
            throw ex;
        }
    }

    @Override
    public ObjectMetadata headObject(ProviderCredentials credentials, String key) {
        try (S3Client client = buildClient(credentials)) {
            var res = client.headObject(HeadObjectRequest.builder()
                    .bucket(credentials.bucketName())
                    .key(key)
                    .build());
            return new ObjectMetadata(
                    key,
                    res.contentLength() != null ? res.contentLength() : 0L,
                    res.contentType(),
                    res.eTag(),
                    res.lastModified()
            );
        }
    }

    @Override
    public void deleteObject(ProviderCredentials credentials, String key) {
        try (S3Client client = buildClient(credentials)) {
            client.deleteObject(DeleteObjectRequest.builder()
                    .bucket(credentials.bucketName())
                    .key(key)
                    .build());
        }
    }

    @Override
    public CopyObjectResult copyObjectSameProvider(ProviderCredentials credentials, String sourceKey, String destKey) {
        try (S3Client client = buildClient(credentials)) {
            var res = client.copyObject(CopyObjectRequest.builder()
                    .sourceBucket(credentials.bucketName())
                    .sourceKey(sourceKey)
                    .destinationBucket(credentials.bucketName())
                    .destinationKey(destKey)
                    .build());
            String eTag = res.copyObjectResult() != null ? res.copyObjectResult().eTag() : null;
            return new CopyObjectResult(destKey, eTag);
        }
    }

    @Override
    public String initiateMultipartUpload(ProviderCredentials credentials, String key, String contentType) {
        try (S3Client client = buildClient(credentials)) {
            var res = client.createMultipartUpload(CreateMultipartUploadRequest.builder()
                    .bucket(credentials.bucketName())
                    .key(key)
                    .contentType(contentType != null ? contentType : "application/octet-stream")
                    .build());
            return res.uploadId();
        }
    }

    @Override
    public MultipartPartResult uploadPart(ProviderCredentials credentials,
                                          String key,
                                          String uploadId,
                                          int partNumber,
                                          InputStream data,
                                          long partSize) {
        try (S3Client client = buildClient(credentials)) {
            var res = client.uploadPart(
                    UploadPartRequest.builder()
                            .bucket(credentials.bucketName())
                            .key(key)
                            .uploadId(uploadId)
                            .partNumber(partNumber)
                            .contentLength(partSize)
                            .build(),
                    RequestBody.fromInputStream(data, partSize)
            );
            return new MultipartPartResult(partNumber, res.eTag(), partSize);
        }
    }

    @Override
    public UploadObjectResult completeMultipartUpload(ProviderCredentials credentials,
                                                      String key,
                                                      String uploadId,
                                                      List<MultipartPartResult> parts) {
        try (S3Client client = buildClient(credentials)) {
            List<CompletedPart> completedParts = parts.stream()
                    .map(p -> CompletedPart.builder().partNumber(p.partNumber()).eTag(p.eTag()).build())
                    .toList();
            var res = client.completeMultipartUpload(CompleteMultipartUploadRequest.builder()
                    .bucket(credentials.bucketName())
                    .key(key)
                    .uploadId(uploadId)
                    .multipartUpload(CompletedMultipartUpload.builder().parts(completedParts).build())
                    .build());
            long totalBytes = parts.stream().mapToLong(MultipartPartResult::bytesUploaded).sum();
            return new UploadObjectResult(key, res.eTag(), totalBytes);
        }
    }

    @Override
    public void abortMultipartUpload(ProviderCredentials credentials, String key, String uploadId) {
        try (S3Client client = buildClient(credentials)) {
            client.abortMultipartUpload(AbortMultipartUploadRequest.builder()
                    .bucket(credentials.bucketName())
                    .key(key)
                    .uploadId(uploadId)
                    .build());
        }
    }

    @Override
    public URL generatePresignedDownloadUrl(ProviderCredentials credentials, String key, Duration ttl) {
        try (S3Presigner presigner = buildPresigner(credentials)) {
            var req = GetObjectPresignRequest.builder()
                    .signatureDuration(ttl)
                    .getObjectRequest(GetObjectRequest.builder()
                            .bucket(credentials.bucketName())
                            .key(key)
                            .build())
                    .build();
            return presigner.presignGetObject(req).url();
        }
    }

    @Override
    public URL generatePresignedUploadUrl(ProviderCredentials credentials,
                                          String key,
                                          String contentType,
                                          long contentLength,
                                          Duration ttl) {
        try (S3Presigner presigner = buildPresigner(credentials)) {
            var req = PutObjectPresignRequest.builder()
                    .signatureDuration(ttl)
                    .putObjectRequest(PutObjectRequest.builder()
                            .bucket(credentials.bucketName())
                            .key(key)
                            .contentType(contentType != null ? contentType : "application/octet-stream")
                            .contentLength(contentLength)
                            .build())
                    .build();
            return presigner.presignPutObject(req).url();
        }
    }

    @Override
    public ProviderUsageReport fetchProviderUsage(ProviderCredentials credentials) {
        return new ProviderUsageReport(
                false,
                null,
                null,
                Instant.now(),
                "S3-compatible API does not expose account billing usage; verify via bucket inventory and configured limits."
        );
    }

    private long parseTotalSize(String contentRange, long fallback) {
        if (contentRange == null || !contentRange.contains("/")) {
            return fallback;
        }
        String total = contentRange.substring(contentRange.indexOf('/') + 1).trim();
        try {
            return Long.parseLong(total);
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }
}
