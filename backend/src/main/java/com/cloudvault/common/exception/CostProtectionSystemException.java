package com.cloudvault.common.exception;

public class CostProtectionSystemException extends RuntimeException {
    public CostProtectionSystemException(String message, Throwable cause) {
        super(message, cause);
    }

    public CostProtectionSystemException(String message) {
        super(message);
    }
}
