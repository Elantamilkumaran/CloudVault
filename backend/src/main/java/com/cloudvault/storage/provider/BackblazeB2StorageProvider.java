package com.cloudvault.storage.provider;

import com.cloudvault.domain.enums.ProviderType;
import org.springframework.stereotype.Component;

@Component
public class BackblazeB2StorageProvider extends AbstractS3CompatibleStorageProvider {

    @Override
    public ProviderType getProviderType() {
        return ProviderType.BACKBLAZE_B2;
    }

    @Override
    protected boolean usePathStyleAccess() {
        return true;
    }
}
