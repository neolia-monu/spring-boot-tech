package io.nexuspay.common.error;

import org.springframework.http.HttpStatus;

public class ResourceNotFoundException extends NexusPayException {

    public ResourceNotFoundException(String message) {
        super(HttpStatus.NOT_FOUND, "resource-not-found", message);
    }
}
