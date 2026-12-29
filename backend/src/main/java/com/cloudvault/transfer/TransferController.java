package com.cloudvault.transfer;

import com.cloudvault.security.SecurityContextHelper;
import com.cloudvault.transfer.TransferService.CreateTransferRequest;
import com.cloudvault.transfer.TransferService.TransferDto;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/transfers")
public class TransferController {

    private final TransferService transferService;
    private final SecurityContextHelper security;

    public TransferController(TransferService transferService, SecurityContextHelper security) {
        this.transferService = transferService;
        this.security = security;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TransferDto create(@Valid @RequestBody CreateTransferRequest request) {
        return transferService.executeTransfer(security.requireCurrentUser().userId(), request);
    }

    @GetMapping
    public List<TransferDto> list() {
        return transferService.listTransfers(security.requireCurrentUser().userId());
    }

    @GetMapping("/{id}")
    public TransferDto get(@PathVariable UUID id) {
        return transferService.getTransfer(security.requireCurrentUser().userId(), id);
    }

    @PostMapping("/{id}/cancel")
    public TransferDto cancel(@PathVariable UUID id) {
        return transferService.cancelTransfer(security.requireCurrentUser().userId(), id);
    }
}
