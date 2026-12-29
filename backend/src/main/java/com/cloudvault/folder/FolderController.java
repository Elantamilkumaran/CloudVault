package com.cloudvault.folder;

import com.cloudvault.folder.FolderService.CreateFolderRequest;
import com.cloudvault.folder.FolderService.FolderDto;
import com.cloudvault.folder.FolderService.RenameFolderRequest;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/folders")
public class FolderController {

    private final FolderService folderService;
    private final SecurityContextHelper security;

    public FolderController(FolderService folderService, SecurityContextHelper security) {
        this.folderService = folderService;
        this.security = security;
    }

    @GetMapping
    public List<FolderDto> list(@RequestParam(required = false) UUID connectionId,
                                @RequestParam(required = false) UUID parentFolderId,
                                @RequestParam(defaultValue = "false") boolean trashed) {
        return folderService.listFolders(security.requireCurrentUser().userId(), connectionId, parentFolderId, trashed);
    }

    @GetMapping("/{id}/breadcrumbs")
    public List<FolderDto> breadcrumbs(@PathVariable UUID id) {
        return folderService.getBreadcrumbs(security.requireCurrentUser().userId(), id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public FolderDto create(@Valid @RequestBody CreateFolderRequest request) {
        return folderService.createFolder(security.requireCurrentUser().userId(), request);
    }

    @PatchMapping("/{id}")
    public FolderDto rename(@PathVariable UUID id, @Valid @RequestBody RenameFolderRequest request) {
        return folderService.renameFolder(security.requireCurrentUser().userId(), id, request);
    }

    @PostMapping("/{id}/restore")
    public FolderDto restore(@PathVariable UUID id) {
        return folderService.restoreFolder(security.requireCurrentUser().userId(), id);
    }

    @DeleteMapping("/{id}")
    public Map<String, String> delete(@PathVariable UUID id,
                                      @RequestParam(defaultValue = "false") boolean permanent) {
        folderService.deleteFolder(security.requireCurrentUser().userId(), id, permanent);
        return Map.of("status", permanent ? "deleted" : "trashed");
    }
}
