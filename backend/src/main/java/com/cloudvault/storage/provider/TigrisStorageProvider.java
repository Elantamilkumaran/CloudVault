package com.cloudvault.storage.provider;

import com.cloudvault.domain.enums.ProviderType;
import org.springframework.stereotype.Component;

@Component
public class TigrisStorageProvider extends AbstractS3CompatibleStorageProvider {

    @Override
    public ProviderType getProviderType() {
        return ProviderType.TIGRIS;
    }

    @Override
    protected boolean usePathStyleAccess() {
        return true;
    }
}
