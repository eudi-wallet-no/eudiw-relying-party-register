package no.eudiw.rp.register.api.v2.endpoints;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import no.eudiw.rp.register.service.RelyingPartyService;
import no.eudiw.rp.register.exception.CascadeRevocationException;
import no.idporten.logging.audit.Audit;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@Tag(
    name = "registration-status-api",
    description = "Registration status operations"
)
@RestController
@RequestMapping("/v2")
@RequiredArgsConstructor
public class V2RegistrationStatusEndpoint {

    private static final String AUDIT_PARTY_REVOKED = "PARTY-REVOKED";
    private static final String AUDIT_SERVICE_REVOKED = "SERVICE-REVOKED";
    private static final String AUDIT_INSTANCE_REVOKED = "INSTANCE-REVOKED";

    private final RelyingPartyService relyingPartyService;

    @Operation(summary = "Revoke a RelyingParty")
    @Audit(auditId = AUDIT_PARTY_REVOKED)
    @PatchMapping("/relying-parties/{id}/revoke")
    public ResponseEntity<Void> revokeRelyingParty(@PathVariable("id") UUID relyingPartyId) {
        return revoke(() -> relyingPartyService.revokeRelyingParty(relyingPartyId));
    }

    // TODO: Support service suspension when the design and the user interface are ready; see ADR 0005 in docs/adr.md.
    @Operation(summary = "Suspend a RelyingPartyService", description = "Service suspension is not supported yet")
    @PatchMapping("/services/{id}/deactivate")
    public ResponseEntity<Void> deactivateRelyingPartyService(
        @PathVariable("id") UUID relyingPartyServiceId
    ) {
        throw new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED, "Service suspension is not supported yet");
    }

    @Operation(summary = "Reactivate a RelyingPartyService", description = "Service activation is not supported yet")
    @PatchMapping("/services/{id}/activate")
    public ResponseEntity<Void> activateRelyingPartyService(
        @PathVariable("id") UUID relyingPartyServiceId
    ) {
        throw new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED, "Service activation is not supported yet");
    }

    @Operation(summary = "Revoke a RelyingPartyService and its instances and certificates")
    @Audit(auditId = AUDIT_SERVICE_REVOKED)
    @PatchMapping("/services/{id}/revoke")
    public ResponseEntity<Void> revokeRelyingPartyService(@PathVariable("id") UUID serviceId) {
        return revoke(() -> relyingPartyService.revokeRelyingPartyService(serviceId));
    }

    @Operation(summary = "Revoke a RelyingPartyInstance and its certificates")
    @Audit(auditId = AUDIT_INSTANCE_REVOKED)
    @PatchMapping("/instances/{id}/revoke")
    public ResponseEntity<Void> revokeRelyingPartyInstance(@PathVariable("id") UUID instanceId) {
        return revoke(() -> relyingPartyService.revokeRelyingPartyInstance(instanceId));
    }

    private ResponseEntity<Void> revoke(Runnable operation) {
        try {
            operation.run();
        } catch (DataAccessException | TransactionException exception) {
            throw new CascadeRevocationException(exception);
        }

        return ResponseEntity.noContent().build();
    }
}
