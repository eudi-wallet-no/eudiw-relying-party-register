package no.idporten.eudiw.rp.admin.service.exception;

import no.idporten.eudiw.rp.admin.exception.AdminServiceException;

public class RevocationUnconfirmedException extends AdminServiceException {
    public RevocationUnconfirmedException(Throwable cause) {
        super("Revocation outcome is unknown", cause);
    }
}
