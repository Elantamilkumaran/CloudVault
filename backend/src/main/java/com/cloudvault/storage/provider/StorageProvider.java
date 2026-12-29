package com.cloudvault.storage.provider;

import com.cloudvault.domain.enums.ProviderType;
import com.cloudvault.storage.provider.StorageProviderModels.BucketInventoryResult;
import com.cloudvault.storage.provider.StorageProviderModels.ConnectionTestResult;
import com.cloudvault.storage.provider.StorageProviderModels.CopyObjectResult;
import com.cloudvault.storage.provider.StorageProviderModels.DownloadedObject;
import com.cloudvault.storage.provider.StorageProviderModels.ListObjectsResult;
import com.cloudvault.storage.provider.StorageProviderModels.MultipartPartResult;
import com.cloudvault.storage.provider.StorageProviderModels.ObjectMetadata;
import com.cloudvault.storage.provider.StorageProviderModels.ProviderUsageReport;
import com.cloudvault.storage.provider.StorageProviderModels.UploadObjectResult;

import java.io.InputStream;
import java.net.URL;
import java.time.Duration;
import java.util.List;

public interface StorageProvider {

    ProviderType getProviderType();

    ConnectionTestResult testConnection(ProviderCredentials credentials);

    BucketInventoryResult inventoryBucket(ProviderCredentials credentials);

    ListObjectsResult listObjects(ProviderCredentials credentials, String prefix, String continuationToken, int maxKeys);

    UploadObjectResult putObject(ProviderCredentials credentials,
                                 String key,
                                 InputStream inputStream,
                                 long contentLength,
                                 String contentType);

    DownloadedObject getObjectStream(ProviderCredentials credentials,
                                     String key,
                                     Long rangeStart,
                                     Long rangeEnd);

    ObjectMetadata headObject(ProviderCredentials credentials, String key);

    void deleteObject(ProviderCredentials credentials, String key);

    CopyObjectResult copyObjectSameProvider(ProviderCredentials credentials, String sourceKey, String destKey);

    String initiateMultipartUpload(ProviderCredentials credentials, String key, String contentType);

    MultipartPartResult uploadPart(ProviderCredentials credentials,
                                   String key,
                                   String uploadId,
                                   int partNumber,
                                   InputStream data,
                                   long partSize);

    UploadObjectResult completeMultipartUpload(ProviderCredentials credentials,
                                               String key,
                                               String uploadId,
                                               List<MultipartPartResult> parts);

    void abortMultipartUpload(ProviderCredentials credentials, String key, String uploadId);

    URL generatePresignedDownloadUrl(ProviderCredentials credentials, String key, Duration ttl);

    URL generatePresignedUploadUrl(ProviderCredentials credentials,
                                   String key,
                                   String contentType,
                                   long contentLength,
                                   Duration ttl);

    ProviderUsageReport fetchProviderUsage(ProviderCredentials credentials);
}
