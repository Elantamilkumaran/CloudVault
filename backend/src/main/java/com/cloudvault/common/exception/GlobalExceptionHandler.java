package com.cloudvault.common.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(CostProtectionBlockedException.class)
    public ResponseEntity<ApiErrorResponse> handleCostProtectionBlocked(CostProtectionBlockedException ex) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("reasonCode", ex.getReasonCode());
        details.put("connectionId", ex.getConnectionId());
        details.put("resourceType", ex.getResourceType());
        details.put("requestClass", ex.getRequestClass());
        details.put("requestedAmount", ex.getRequestedAmount());
        details.put("remainingSafeAllowance", ex.getRemainingSafeAllowance());
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(
                new ApiErrorResponse("COST_PROTECTION_BLOCKED", ex.getMessage(), Instant.now(), details)
        );
    }

    @ExceptionHandler(CostProtectionSystemException.class)
    public ResponseEntity<ApiErrorResponse> handleCostSystemFailure(CostProtectionSystemException ex) {
        log.error("Cost protection fail-closed trigger: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(
                new ApiErrorResponse(
                        "COST_PROTECTION_FAIL_CLOSED",
                        "Operation blocked: cost-protection verification could not be completed safely.",
                        Instant.now(),
                        Map.of()
                )
        );
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNotFound(ResourceNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(
                new ApiErrorResponse("NOT_FOUND", ex.getMessage(), Instant.now(), Map.of())
        );
    }

    @ExceptionHandler(BadRequestException.class)
    public ResponseEntity<ApiErrorResponse> handleBadRequest(BadRequestException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(
                new ApiErrorResponse("BAD_REQUEST", ex.getMessage(), Instant.now(), Map.of())
        );
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiErrorResponse> handleMaxUpload(MaxUploadSizeExceededException ex) {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(
                new ApiErrorResponse("FILE_TOO_LARGE", "Uploaded payload exceeds configured maximum upload size.", Instant.now(), Map.of())
        );
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleValidation(MethodArgumentNotValidException ex) {
        Map<String, Object> fieldErrors = new LinkedHashMap<>();
        for (FieldError err : ex.getBindingResult().getFieldErrors()) {
            fieldErrors.put(err.getField(), err.getDefaultMessage());
        }
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(
                new ApiErrorResponse("VALIDATION_FAILED", "Request validation failed.", Instant.now(), fieldErrors)
        );
    }

    @ExceptionHandler({SecurityException.class, AccessDeniedException.class})
    public ResponseEntity<ApiErrorResponse> handleSecurity(Exception ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(
                new ApiErrorResponse("FORBIDDEN", "Access denied.", Instant.now(), Map.of())
        );
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiErrorResponse> handleMethodNotAllowed(HttpRequestMethodNotSupportedException ex) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).body(
                new ApiErrorResponse("METHOD_NOT_ALLOWED", "HTTP method not supported for this endpoint.", Instant.now(), Map.of())
        );
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNoResource(NoResourceFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(
                new ApiErrorResponse("NOT_FOUND", "Endpoint not found.", Instant.now(), Map.of())
        );
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MissingServletRequestParameterException.class})
    public ResponseEntity<ApiErrorResponse> handleMalformedRequest(Exception ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(
                new ApiErrorResponse("BAD_REQUEST", "Malformed or incomplete request.", Instant.now(), Map.of())
        );
    }

    @ExceptionHandler(S3Exception.class)
    public ResponseEntity<ApiErrorResponse> handleS3Exception(S3Exception ex) {
        String code = ex.awsErrorDetails() != null && ex.awsErrorDetails().errorCode() != null
                ? ex.awsErrorDetails().errorCode()
                : "PROVIDER_ERROR";
        String msg = ex.awsErrorDetails() != null && ex.awsErrorDetails().errorMessage() != null
                ? ex.awsErrorDetails().errorMessage()
                : "Cloud storage provider rejected the request (HTTP " + ex.statusCode() + ").";
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(
                new ApiErrorResponse(code, msg, Instant.now(), Map.of("providerStatus", ex.statusCode()))
        );
    }

    @ExceptionHandler(SdkException.class)
    public ResponseEntity<ApiErrorResponse> handleSdkException(SdkException ex) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(
                new ApiErrorResponse("PROVIDER_UNREACHABLE", "Unable to reach cloud storage provider: " + ex.getMessage(), Instant.now(), Map.of())
        );
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpected(Exception ex) {
        log.error("Unhandled request error: {}", ex.getClass().getSimpleName());
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(
                new ApiErrorResponse("INTERNAL_ERROR", "An unexpected error occurred.", Instant.now(), Map.of())
        );
    }
}
