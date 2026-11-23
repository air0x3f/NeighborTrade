package com.neighbortrade.common.api;

import org.springframework.http.HttpStatus;

/**
 * Stable API error identifiers. HTTP status codes are kept next to the code so
 * controllers and the exception handler return consistent responses.
 */
public enum ErrorCode {

    OK("OK", "success", HttpStatus.OK),
    VALIDATION_ERROR("VALIDATION_ERROR", "Request validation failed", HttpStatus.BAD_REQUEST),
    UNAUTHORIZED("UNAUTHORIZED", "Authentication is required", HttpStatus.UNAUTHORIZED),
    INVALID_CREDENTIALS("INVALID_CREDENTIALS", "Invalid username or password", HttpStatus.UNAUTHORIZED),
    FORBIDDEN("FORBIDDEN", "Access is denied", HttpStatus.FORBIDDEN),
    NOT_FOUND("NOT_FOUND", "Resource not found", HttpStatus.NOT_FOUND),
    CONFLICT("CONFLICT", "Request conflicts with an existing resource", HttpStatus.CONFLICT),
    ACCOUNT_ALREADY_EXISTS("ACCOUNT_ALREADY_EXISTS", "Account already exists", HttpStatus.CONFLICT),
    ACCOUNT_RESTRICTED("ACCOUNT_RESTRICTED", "Account restrictions prevent this action; notices and history remain available", HttpStatus.FORBIDDEN),
    PRODUCT_VERSION_CONFLICT("PRODUCT_VERSION_CONFLICT", "Product was modified by another request", HttpStatus.CONFLICT),
    PRODUCT_STATE_CONFLICT("PRODUCT_STATE_CONFLICT", "Product state does not allow this operation", HttpStatus.CONFLICT),
    PRODUCT_RESERVED("PRODUCT_RESERVED", "Product has an active reservation", HttpStatus.CONFLICT),
    PRODUCT_AUDIT_LOCKED("PRODUCT_AUDIT_LOCKED", "Product is awaiting audit and cannot be modified", HttpStatus.CONFLICT),
    PRODUCT_ALREADY_SUBMITTED("PRODUCT_ALREADY_SUBMITTED", "Product is already awaiting audit", HttpStatus.CONFLICT),
    PRODUCT_SELF_REVIEW_NOT_ALLOWED("PRODUCT_SELF_REVIEW_NOT_ALLOWED", "Auditors and administrators cannot review their own products", HttpStatus.CONFLICT),
    RESERVATION_NOT_FOUND("RESERVATION_NOT_FOUND", "Reservation not found", HttpStatus.NOT_FOUND),
    RESERVATION_FORBIDDEN("RESERVATION_FORBIDDEN", "You are not allowed to access this reservation", HttpStatus.FORBIDDEN),
    RESERVATION_STATE_CONFLICT("RESERVATION_STATE_CONFLICT", "Reservation state does not allow this operation", HttpStatus.CONFLICT),
    RESERVATION_ALREADY_ACTIVE("RESERVATION_ALREADY_ACTIVE", "Product already has an active reservation", HttpStatus.CONFLICT),
    WAITLIST_PRIORITY("WAITLIST_PRIORITY", "An eligible waitlist offer is required; refresh the waitlist", HttpStatus.CONFLICT),
    HANDOVER_TIME_CONFLICT("HANDOVER_TIME_CONFLICT", "This handover time overlaps an existing confirmed arrangement", HttpStatus.CONFLICT),
    RESERVATION_SELF_NOT_ALLOWED("RESERVATION_SELF_NOT_ALLOWED", "Sellers cannot reserve their own products", HttpStatus.CONFLICT),
    RESERVATION_PRODUCT_NOT_AVAILABLE("RESERVATION_PRODUCT_NOT_AVAILABLE", "Product is not available for reservation", HttpStatus.CONFLICT),
    RESERVATION_RESPONSE_EXPIRED("RESERVATION_RESPONSE_EXPIRED", "The seller response window has expired", HttpStatus.CONFLICT),
    RESERVATION_SNAPSHOT_FAILED("RESERVATION_SNAPSHOT_FAILED", "Reservation snapshot could not be created", HttpStatus.INTERNAL_SERVER_ERROR),
    CANCELLATION_NOT_FOUND("CANCELLATION_NOT_FOUND", "Cancellation request not found", HttpStatus.NOT_FOUND),
    CANCELLATION_STATE_CONFLICT("CANCELLATION_STATE_CONFLICT", "Cancellation request cannot be processed in its current state", HttpStatus.CONFLICT),
    CANCELLATION_DEADLINE_PASSED("CANCELLATION_DEADLINE_PASSED", "Cancellation has entered platform review", HttpStatus.CONFLICT),
    TRADE_ARRANGEMENT_NOT_FOUND("TRADE_ARRANGEMENT_NOT_FOUND", "Trade arrangement not found", HttpStatus.NOT_FOUND),
    TRADE_ARRANGEMENT_STATE_CONFLICT("TRADE_ARRANGEMENT_STATE_CONFLICT", "Trade arrangement state does not allow this operation", HttpStatus.CONFLICT),
    TRADE_ARRANGEMENT_VERSION_CONFLICT("TRADE_ARRANGEMENT_VERSION_CONFLICT", "Refresh the latest trade arrangement version before proposing changes", HttpStatus.CONFLICT),
    COMPLETION_STATE_CONFLICT("COMPLETION_STATE_CONFLICT", "Reservation is not ready for completion confirmation", HttpStatus.CONFLICT),
    COMPLETION_CONTEXT_CONFLICT("COMPLETION_CONTEXT_CONFLICT", "Refresh the completion context after negotiation changes", HttpStatus.CONFLICT),
    REVIEW_NOT_ALLOWED("REVIEW_NOT_ALLOWED", "Only completed transactions can be reviewed by their participants", HttpStatus.CONFLICT),
    REVIEW_ALREADY_EXISTS("REVIEW_ALREADY_EXISTS", "Your review already exists with different content", HttpStatus.CONFLICT),
    IDEMPOTENCY_CONFLICT("IDEMPOTENCY_CONFLICT", "Idempotency key was reused with different content", HttpStatus.CONFLICT),
    PAYLOAD_TOO_LARGE("PAYLOAD_TOO_LARGE", "Uploaded payload is too large", HttpStatus.PAYLOAD_TOO_LARGE),
    METHOD_NOT_ALLOWED("METHOD_NOT_ALLOWED", "HTTP method not allowed", HttpStatus.METHOD_NOT_ALLOWED),
    ASSISTANT_NOT_CONFIGURED("ASSISTANT_NOT_CONFIGURED", "The assistant model is not configured", HttpStatus.SERVICE_UNAVAILABLE),
    ASSISTANT_UNAVAILABLE("ASSISTANT_UNAVAILABLE", "The assistant could not obtain a model response", HttpStatus.SERVICE_UNAVAILABLE),
    ASSISTANT_BUSY("ASSISTANT_BUSY", "The assistant has no capacity for this request", HttpStatus.TOO_MANY_REQUESTS),
    RATE_LIMITED("RATE_LIMITED", "Too many requests; try again later", HttpStatus.TOO_MANY_REQUESTS),
    SERVICE_UNAVAILABLE("SERVICE_UNAVAILABLE", "Service is temporarily unavailable", HttpStatus.SERVICE_UNAVAILABLE),
    INTERNAL_ERROR("INTERNAL_ERROR", "Internal server error", HttpStatus.INTERNAL_SERVER_ERROR);

    private final String code;
    private final String defaultMessage;
    private final HttpStatus status;

    ErrorCode(String code, String defaultMessage, HttpStatus status) {
        this.code = code;
        this.defaultMessage = defaultMessage;
        this.status = status;
    }

    public String code() {
        return code;
    }

    public String defaultMessage() {
        return defaultMessage;
    }

    public HttpStatus status() {
        return status;
    }
}
