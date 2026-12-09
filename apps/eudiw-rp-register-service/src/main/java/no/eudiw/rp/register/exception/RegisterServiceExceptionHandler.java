package no.eudiw.rp.register.exception;

import lombok.extern.slf4j.Slf4j;
import no.eudiw.rp.register.api.resource.ErrorResponseResource;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;

@Slf4j
@ControllerAdvice
@Order(80)
public class RegisterServiceExceptionHandler {

    @ExceptionHandler(NotFoundException.class)
    public ResponseEntity<ErrorResponseResource> handleRelyingPartyNotFoundException(NotFoundException e) {
        return AppExceptionHandler.errorResponseEntity(HttpStatus.NOT_FOUND, "not_found", e.getMessage());
    }

    @ExceptionHandler(AlreadyExistsException.class)
    public ResponseEntity<ErrorResponseResource> handleRelyingPartyAlreadyExistsException(AlreadyExistsException e) {
        return AppExceptionHandler.errorResponseEntity(HttpStatus.BAD_REQUEST, "already_exists", e.getMessage());
    }

    @ExceptionHandler(BadRequestException.class)
    public ResponseEntity<ErrorResponseResource> handleBadRequestException(BadRequestException e) {
        return AppExceptionHandler.errorResponseEntity(HttpStatus.BAD_REQUEST, "invalid_request", e.getMessage());
    }

    @ExceptionHandler(ResourceDeletedException.class)
    public ResponseEntity<ErrorResponseResource> handleResourceDeletedException(ResourceDeletedException e) {
        return AppExceptionHandler.errorResponseEntity(HttpStatus.GONE, "resource_deleted", e.getMessage());
    }

    @ExceptionHandler(CertificateConversionException.class)
    public ResponseEntity<ErrorResponseResource> handleCertificateConversionException(CertificateConversionException e) {
        return AppExceptionHandler.errorResponseEntity(HttpStatus.BAD_REQUEST, "invalid_request", e.getMessage());
    }

    @ExceptionHandler(UnauthorizedRequestException.class)
    public ResponseEntity<ErrorResponseResource> handleUnauthorizedRequestException(UnauthorizedRequestException e) {
        return genericInternalErrorResponse("Unauthorized request (missing/bad API key?)", e);
    }

    @ExceptionHandler(UnrecognizedErrorResponseException.class)
    public ResponseEntity<ErrorResponseResource> handleUnrecognizedErrorResponseException(
        UnrecognizedErrorResponseException e) {
        return genericInternalErrorResponse("Unrecognized error response from external service", e);
    }

    @ExceptionHandler(ErrorResponseException.class)
    public ResponseEntity<ErrorResponseResource> handleErrorResponseException(ErrorResponseException e) {
        return genericInternalErrorResponse("Request rejected by external service", e, e.getLogMessage());
    }

    @ExceptionHandler(RegisterServiceException.class)
    public ResponseEntity<ErrorResponseResource> handleServiceException(RegisterServiceException e) {
        return genericInternalErrorResponse(e.getLogMessage(), e);
    }

    @ExceptionHandler(CascadeRevocationException.class)
    public ResponseEntity<ErrorResponseResource> handleCascadeRevocationException(CascadeRevocationException e) {
        log.error("Cascade revocation failed; some certificates may already be revoked", e);
        return AppExceptionHandler.errorResponseEntity(
            HttpStatus.INTERNAL_SERVER_ERROR, "server_error",
            "Revocation failed. Some certificates may already be revoked. Retry the same revocation.");
    }

    private ResponseEntity<ErrorResponseResource> genericInternalErrorResponse(String errorDescription, Exception e) {
        log.error("{}: {}", errorDescription, e.getMessage(), e);
        return AppExceptionHandler.errorResponseEntity(
            HttpStatus.INTERNAL_SERVER_ERROR, "server_error", errorDescription);
    }

    private ResponseEntity<ErrorResponseResource> genericInternalErrorResponse(String errorDescription, Exception e, String logMessage) {
        log.error("{}: {}", errorDescription, logMessage, e);
        return AppExceptionHandler.errorResponseEntity(
            HttpStatus.INTERNAL_SERVER_ERROR, "server_error", errorDescription);
    }
}
