package com.cloudvault.storage.provider;

import com.cloudvault.common.exception.CostProtectionSystemException;
import com.cloudvault.domain.enums.OperationType;
import com.cloudvault.domain.enums.ProviderType;
import com.cloudvault.domain.enums.RequestClass;
import org.springframework.stereotype.Component;

@Component
public class ProviderRequestClassifier {

    public RequestClass classify(ProviderType provider, OperationType operationType) {
        if (provider == null || operationType == null) {
            throw new CostProtectionSystemException("Cannot classify request: provider or operationType is null");
        }
        return switch (provider) {
            case BACKBLAZE_B2 -> switch (operationType) {
                case DOWNLOAD_OBJECT, PREVIEW_OBJECT, RANGE_STREAM, HEAD_OBJECT -> RequestClass.B2_CLASS_B;
                case DELETE_OBJECT, MULTIPART_ABORT -> RequestClass.B2_CLASS_A;
                case TEST_CONNECTION, INVENTORY_BUCKET, LIST_OBJECTS, UPLOAD_OBJECT,
                        MULTIPART_INITIATE, MULTIPART_UPLOAD_PART, MULTIPART_COMPLETE,
                        COPY_OBJECT, RENAME_OBJECT, CREATE_FOLDER_MARKER,
                        CROSS_PROVIDER_COPY, CROSS_PROVIDER_MOVE,
                        RECONCILE_USAGE, RETRY_OPERATION -> RequestClass.B2_CLASS_C;
            };
            case TIGRIS -> switch (operationType) {
                case DOWNLOAD_OBJECT, PREVIEW_OBJECT, RANGE_STREAM, HEAD_OBJECT -> RequestClass.TIGRIS_CLASS_B;
                case DELETE_OBJECT, MULTIPART_ABORT -> RequestClass.TIGRIS_DELETE_OP;
                case TEST_CONNECTION, INVENTORY_BUCKET, LIST_OBJECTS, UPLOAD_OBJECT,
                        MULTIPART_INITIATE, MULTIPART_UPLOAD_PART, MULTIPART_COMPLETE,
                        COPY_OBJECT, RENAME_OBJECT, CREATE_FOLDER_MARKER,
                        CROSS_PROVIDER_COPY, CROSS_PROVIDER_MOVE,
                        RECONCILE_USAGE, RETRY_OPERATION -> RequestClass.TIGRIS_CLASS_A;
            };
        };
    }
}
