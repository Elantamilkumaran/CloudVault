package com.cloudvault.file;

import com.cloudvault.domain.enums.TransferType;
import com.cloudvault.file.FileService.BulkDeleteRequest;
import com.cloudvault.file.FileService.CopyMoveRequest;
import com.cloudvault.file.FileService.FileDto;
import com.cloudvault.file.FileService.PresignedPreviewDto;
import com.cloudvault.file.FileService.RenameFileRequest;
import com.cloudvault.file.FileService.StarRequest;
import com.cloudvault.security.SecurityContextHelper;
import jakarta.validation.Valid;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/files")
public class FileController {

    private final FileService fileService;
    private final SecurityContextHelper security;

    public FileController(FileService fileService, SecurityContextHelper security) {
        this.fileService = fileService;
        this.security = security;
    }

    @GetMapping
    public List<FileDto> list(@RequestParam(required = false) UUID connectionId,
                              @RequestParam(required = false) UUID folderId,
                              @RequestParam(required = false) String search,
                              @RequestParam(defaultValue = "false") boolean starred,
                              @RequestParam(defaultValue = "false") boolean trashed,
                              @RequestParam(defaultValue = "false") boolean recent,
                              @RequestParam(defaultValue = "name") String sortBy,
                              @RequestParam(defaultValue = "asc") String sortDir) {
        return fileService.listFiles(
                security.requireCurrentUser().userId(),
                connectionId, folderId, search, starred, trashed, recent, sortBy, sortDir
        );
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public List<FileDto> upload(@RequestParam UUID connectionId,
                                @RequestParam(required = false) UUID folderId,
                                @RequestPart("files") List<MultipartFile> files) {
        return fileService.uploadFiles(security.requireCurrentUser().userId(), connectionId, folderId, files);
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<InputStreamResource> download(@PathVariable UUID id,
                                                        @RequestHeader(value = HttpHeaders.RANGE, required = false) String rangeHeader,
                                                        @RequestParam(defaultValue = "false") boolean inline) {
        return fileService.downloadOrStream(security.requireCurrentUser().userId(), id, rangeHeader, inline);
    }

    @GetMapping("/{id}/preview-url")
    public PresignedPreviewDto previewUrl(@PathVariable UUID id) {
        return fileService.generatePreviewUrl(security.requireCurrentUser().userId(), id);
    }

    @PatchMapping("/{id}/rename")
    public FileDto rename(@PathVariable UUID id, @Valid @RequestBody RenameFileRequest request) {
        return fileService.renameFile(security.requireCurrentUser().userId(), id, request.fileName());
    }

    @PatchMapping("/{id}/star")
    public FileDto star(@PathVariable UUID id, @RequestBody StarRequest request) {
        return fileService.setStarred(security.requireCurrentUser().userId(), id, request.starred());
    }

    @PostMapping("/{id}/trash")
    public FileDto trash(@PathVariable UUID id) {
        return fileService.setTrashed(security.requireCurrentUser().userId(), id, true);
    }

    @PostMapping("/{id}/restore")
    public FileDto restore(@PathVariable UUID id) {
        return fileService.setTrashed(security.requireCurrentUser().userId(), id, false);
    }

    @DeleteMapping("/{id}")
    public Map<String, String> delete(@PathVariable UUID id,
                                      @RequestParam(defaultValue = "false") boolean permanent) {
        fileService.deleteFile(security.requireCurrentUser().userId(), id, permanent);
        return Map.of("status", permanent ? "deleted" : "trashed");
    }

    @PostMapping("/bulk-delete")
    public Map<String, String> bulkDelete(@Valid @RequestBody BulkDeleteRequest request) {
        fileService.bulkDelete(security.requireCurrentUser().userId(), request.fileIds(), request.permanent());
        return Map.of("status", request.permanent() ? "deleted" : "trashed");
    }

    @PostMapping("/{id}/copy")
    public Object copy(@PathVariable UUID id, @Valid @RequestBody CopyMoveRequest request) {
        return fileService.copyOrMoveFile(security.requireCurrentUser().userId(), id, request, TransferType.COPY);
    }

    @PostMapping("/{id}/move")
    public Object move(@PathVariable UUID id, @Valid @RequestBody CopyMoveRequest request) {
        return fileService.copyOrMoveFile(security.requireCurrentUser().userId(), id, request, TransferType.MOVE);
    }
}
