package com.cloudvault.storage.provider;

import com.cloudvault.domain.enums.OperationType;
import com.cloudvault.domain.enums.ProviderType;
import com.cloudvault.domain.enums.RequestClass;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ProviderAdapterTest {

    private final ProviderRequestClassifier classifier = new ProviderRequestClassifier();
    private final BackblazeB2StorageProvider b2Provider = new BackblazeB2StorageProvider();
    private final TigrisStorageProvider tigrisProvider = new TigrisStorageProvider();

    @Test
    void requestClassifierSeparatesB2AndTigrisClasses() {
        assertThat(classifier.classify(ProviderType.BACKBLAZE_B2, OperationType.UPLOAD_OBJECT))
                .isEqualTo(RequestClass.B2_CLASS_C);
        assertThat(classifier.classify(ProviderType.BACKBLAZE_B2, OperationType.DOWNLOAD_OBJECT))
                .isEqualTo(RequestClass.B2_CLASS_B);
        assertThat(classifier.classify(ProviderType.BACKBLAZE_B2, OperationType.DELETE_OBJECT))
                .isEqualTo(RequestClass.B2_CLASS_A);

        assertThat(classifier.classify(ProviderType.TIGRIS, OperationType.UPLOAD_OBJECT))
                .isEqualTo(RequestClass.TIGRIS_CLASS_A);
        assertThat(classifier.classify(ProviderType.TIGRIS, OperationType.DOWNLOAD_OBJECT))
                .isEqualTo(RequestClass.TIGRIS_CLASS_B);
        assertThat(classifier.classify(ProviderType.TIGRIS, OperationType.DELETE_OBJECT))
                .isEqualTo(RequestClass.TIGRIS_DELETE_OP);
    }

    @Test
    void providerUsageDoesNotFabricateZeroWhenUnsupported() {
        var b2Creds = new ProviderCredentials(
                ProviderType.BACKBLAZE_B2, "c1test",
                "https://s3.us-east-005.backblazeb2.com", "us-east-005",
                "key", "b2-super-sensitive-value"
        );
        var tigrisCreds = new ProviderCredentials(
                ProviderType.TIGRIS, "cloudvault-test-tigris",
                "https://t3.storage.dev", "auto",
                "key", "tigris-super-sensitive-value"
        );

        assertThat(b2Provider.getProviderType()).isEqualTo(ProviderType.BACKBLAZE_B2);
        assertThat(tigrisProvider.getProviderType()).isEqualTo(ProviderType.TIGRIS);

        var b2Report = b2Provider.fetchProviderUsage(b2Creds);
        var tigrisReport = tigrisProvider.fetchProviderUsage(tigrisCreds);

        assertThat(b2Report.supported()).isFalse();
        assertThat(b2Report.reportedStorageBytes()).isNull();
        assertThat(tigrisReport.supported()).isFalse();
        assertThat(tigrisReport.reportedStorageBytes()).isNull();

        assertThat(b2Creds.toString()).doesNotContain("b2-super-sensitive-value");
        assertThat(tigrisCreds.toString()).doesNotContain("tigris-super-sensitive-value");
    }
}
