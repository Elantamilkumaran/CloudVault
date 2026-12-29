package com.cloudvault.storage.provider;

import com.cloudvault.domain.enums.ProviderType;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class StorageProviderRegistry {

    private final List<StorageProvider> providerList;

    public StorageProviderRegistry(List<StorageProvider> providerList) {
        this.providerList = providerList;
    }

    public StorageProvider getProvider(ProviderType type) {
        return providerList.stream()
                .filter(p -> p.getProviderType() == type)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Unsupported storage provider: " + type));
    }
}
