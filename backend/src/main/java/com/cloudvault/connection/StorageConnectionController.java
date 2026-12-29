package com.cloudvault.connection;

import com.cloudvault.connection.ConnectionDtos.ConnectionResponse;
import com.cloudvault.connection.ConnectionDtos.ConnectionTestResponse;
import com.cloudvault.connection.ConnectionDtos.CreateConnectionRequest;
import com.cloudvault.connection.ConnectionDtos.RotateCredentialsRequest;
import com.cloudvault.security.SecurityContextHelper;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/storage/connections")
public class StorageConnectionController {

    private final StorageConnectionService connectionService;
    private final SecurityContextHelper security;

    public StorageConnectionController(StorageConnectionService connectionService,
                                       SecurityContextHelper security) {
        this.connectionService = connectionService;
        this.security = security;
    }

    @GetMapping
    public List<ConnectionResponse> list() {
        return connectionService.listConnections(security.requireCurrentUser().userId());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ConnectionResponse create(@Valid @RequestBody CreateConnectionRequest request) {
        return connectionService.createConnection(security.requireCurrentUser().userId(), request);
    }

    @PostMapping("/{id}/test")
    public ConnectionTestResponse test(@PathVariable UUID id) {
        return connectionService.testAndInventoryConnection(security.requireCurrentUser().userId(), id);
    }

    @PostMapping("/{id}/reconcile")
    public ConnectionTestResponse reconcile(@PathVariable UUID id) {
        return connectionService.testAndInventoryConnection(security.requireCurrentUser().userId(), id);
    }

    @PatchMapping("/{id}/credentials")
    public Map<String, String> rotateCredentials(@PathVariable UUID id,
                                                 @Valid @RequestBody RotateCredentialsRequest request) {
        connectionService.rotateCredentials(security.requireCurrentUser().userId(), id, request);
        return Map.of("status", "credentials_rotated_pending_verification");
    }

    @DeleteMapping("/{id}")
    public Map<String, String> disconnect(@PathVariable UUID id) {
        connectionService.disconnectConnection(security.requireCurrentUser().userId(), id);
        return Map.of("status", "disconnected");
    }
}
