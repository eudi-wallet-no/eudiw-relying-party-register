package no.eudiw.rp.register.exception;

public class CascadeRevocationException extends RegisterServiceException {
    public CascadeRevocationException(Throwable cause) {
        super("Cascade revocation failed", cause);
    }
}
