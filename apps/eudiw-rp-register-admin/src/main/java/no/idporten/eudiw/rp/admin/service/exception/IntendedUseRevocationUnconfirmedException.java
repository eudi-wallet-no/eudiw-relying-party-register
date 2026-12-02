package no.idporten.eudiw.rp.admin.service.exception;

import no.idporten.eudiw.rp.admin.exception.AdminServiceException;

public class IntendedUseRevocationUnconfirmedException extends AdminServiceException {
    public IntendedUseRevocationUnconfirmedException(Throwable cause) {
        super("Unable to confirm IntendedUse revocation", cause);
    }
}
