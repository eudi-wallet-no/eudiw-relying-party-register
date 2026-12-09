package no.eudiw.rp.register.api.v2.endpoints;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import no.eudiw.rp.register.api.v2.V2ApiService;
import no.eudiw.rp.register.api.v2.resource.RelyingPartyEntitlementResource;
import no.eudiw.rp.register.api.v2.endpoints.entities.AccessCertificateRequest;
import no.eudiw.rp.register.api.v2.endpoints.entities.CertificateResponse;
import no.eudiw.rp.register.api.v2.endpoints.entities.CertificatesResponse;
import no.eudiw.rp.register.api.v2.endpoints.entities.CreateIntendedUseRequest;
import no.eudiw.rp.register.api.v2.endpoints.entities.CreateInstanceRequest;
import no.eudiw.rp.register.api.v2.endpoints.entities.CreateRelyingPartyRequest;
import no.eudiw.rp.register.api.v2.endpoints.entities.EntitlementsResponse;
import no.eudiw.rp.register.api.v2.endpoints.entities.IntendedUseReplacementResponse;
import no.eudiw.rp.register.api.v2.endpoints.entities.IntendedUseResponse;
import no.eudiw.rp.register.api.v2.endpoints.entities.RelyingPartyInformationRequest;
import no.eudiw.rp.register.api.v2.endpoints.entities.IssuerCertificateRequest;
import no.eudiw.rp.register.api.v2.endpoints.entities.RegistrationDetailsResponse;
import no.eudiw.rp.register.api.v2.endpoints.entities.RegistrationSummaryResponse;
import no.eudiw.rp.register.api.v2.endpoints.entities.RelyingPartyEaasRequest;
import no.eudiw.rp.register.api.v2.endpoints.entities.RelyingPartyEntitlementsRequest;
import no.eudiw.rp.register.api.v2.endpoints.entities.RelyingPartyInstanceRequest;
import no.eudiw.rp.register.api.v2.endpoints.entities.RelyingPartyInstanceResponse;
import no.eudiw.rp.register.api.v2.endpoints.entities.RelyingPartyRequest;
import no.eudiw.rp.register.api.v2.endpoints.entities.RelyingPartyResponse;
import no.eudiw.rp.register.api.v2.endpoints.entities.RelyingPartyServiceInformationRequest;
import no.eudiw.rp.register.api.v2.endpoints.entities.RelyingPartyServiceEntitlementsRequest;
import no.eudiw.rp.register.api.v2.endpoints.entities.RelyingPartyServiceRequest;
import no.eudiw.rp.register.api.v2.endpoints.entities.RelyingPartyServiceResponse;
import no.idporten.logging.audit.Audit;
import no.idporten.validators.orgnr.Orgnr;
import org.springframework.data.web.PagedModel;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@Tag(
    name = "registration-v2-api",
    description = "Internal registration API"
)
@Validated
@RestController
@RequestMapping("/v2")
@RequiredArgsConstructor
public class V2ResourcesEndpoint {

    private static final String AUDIT_PARTY_CREATED = "V2-WALLET-RELYING-PARTY-CREATED";
    private static final String AUDIT_INSTANCE_CREATED = "V2-INSTANCE-CREATED";
    private static final String AUDIT_PARTY_UPDATED = "V2-WALLET-RELYING-PARTY-UPDATED";
    private static final String AUDIT_SERVICE_CREATED =
        "V2-WALLET-RELYING-PARTY-SERVICE-CREATED";
    private static final String AUDIT_SERVICE_UPDATED =
        "V2-WALLET-RELYING-PARTY-SERVICE-UPDATED";
    private static final String AUDIT_RELYING_PARTY_INSTANCE_CREATED = "V2-RELYING-PARTY-INSTANCE-CREATED";
    private static final String AUDIT_RELYING_PARTY_INSTANCE_UPDATED = "V2-RELYING-PARTY-INSTANCE-UPDATED";
    private static final String AUDIT_INTENDED_USE_CREATED = "V2-INTENDED-USE-CREATED";
    private static final String AUDIT_INTENDED_USE_REVOKED = "V2-INTENDED-USE-REVOKED";
    private static final String AUDIT_INTENDED_USE_REPLACED = "V2-INTENDED-USE-REPLACED";
    private static final String AUDIT_ACCESS_CERTIFICATE_CREATED = "V2-ACCESS-CERTIFICATE-CREATED";
    private static final String AUDIT_ISSUER_CERTIFICATE_CREATED = "V2-ISSUER-CERTIFICATE-CREATED";
    private static final String AUDIT_ACCESS_CERTIFICATE_REVOKED = "V2-ACCESS-CERTIFICATE-REVOKED";
    private static final String AUDIT_ISSUER_CERTIFICATE_REVOKED = "V2-ISSUER-CERTIFICATE-REVOKED";

    private final V2ApiService v2ApiService;

    @Operation(description = "Creates a service and an instance for an organization.")
    @Audit(auditId = AUDIT_INSTANCE_CREATED)
    @PostMapping(path = "/instances", consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<RelyingPartyInstanceResponse> createInstance(
        @Valid @RequestBody CreateInstanceRequest request
    ) {
        return ResponseEntity.ok(v2ApiService.createInstance(request));
    }

    @Operation(
        summary = "Create a RelyingParty",
        description = "Returns 400 if the organization number already exists; find it with GET /v2/relying-parties?orgno={orgno}."
    )
    @Audit(auditId = AUDIT_PARTY_CREATED)
    @PostMapping(path = "/relying-parties", consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<RelyingPartyResponse> createRelyingParty(
        @Valid @RequestBody CreateRelyingPartyRequest request
    ) {
        return ResponseEntity.ok(v2ApiService.createRelyingParty(request));
    }

    @Operation(summary = "Get a RelyingParty")
    @GetMapping(path = "/relying-parties/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    public RelyingPartyResponse getRelyingParty(@PathVariable("id") UUID relyingPartyId) {
        return v2ApiService.getRelyingParty(relyingPartyId);
    }

    @Operation(summary = "Find by organization number or list relying parties")
    @GetMapping(path = "/relying-parties", produces = MediaType.APPLICATION_JSON_VALUE)
    public PagedModel<RelyingPartyResponse> searchRelyingParties(
        @Orgnr
        @RequestParam(required = false) String orgno,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "25") int pageSize,
        @RequestParam(required = false) String sort
    ) {
        return new PagedModel<>(v2ApiService.searchRelyingParties(orgno, page, pageSize, sort));
    }

    @Operation(
        summary = "Replace editable relying party properties",
        description = "Replaces editable properties only; omitted optional properties are cleared and relations preserved."
    )
    @Audit(auditId = AUDIT_PARTY_UPDATED)
    @PutMapping(path = "/relying-parties/{id}", consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE)
    public RelyingPartyResponse updateRelyingParty(
        @PathVariable("id") UUID relyingPartyId,
        @Valid @RequestBody RelyingPartyRequest request
    ) {
        return v2ApiService.updateRelyingParty(relyingPartyId, request);
    }

    @Operation(
        summary = "Update RelyingParty information",
        description = "Replaces trade name and country, including for inactive relying parties. "
            + "A missing or blank trade name clears the alias. Postal addresses, emails, phone numbers and information URIs "
            + "are replaced only when present; an empty list clears them. Other relying party data and related resources are preserved."
    )
    @Audit(auditId = AUDIT_PARTY_UPDATED)
    @PatchMapping(path = "/relying-parties/{id}", consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE)
    public RelyingPartyResponse updateRelyingPartyInformation(
        @PathVariable("id") UUID relyingPartyId,
        @Valid @RequestBody RelyingPartyInformationRequest request
    ) {
        return v2ApiService.updateRelyingPartyInformation(relyingPartyId, request);
    }

    @Operation(summary = "Create a RelyingPartyService")
    @Audit(auditId = AUDIT_SERVICE_CREATED)
    @PostMapping(path = "/relying-parties/{relyingPartyId}/services", consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<RelyingPartyServiceResponse> createRelyingPartyService(
        @Parameter(description = "Parent RelyingParty identifier")
        @PathVariable("relyingPartyId") UUID relyingPartyId,
        @Valid @RequestBody RelyingPartyServiceRequest request
    ) {
        return ResponseEntity.ok(v2ApiService.createRelyingPartyService(relyingPartyId, request));
    }

    @Operation(summary = "Get a RelyingPartyService")
    @GetMapping(path = "/services/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    public RelyingPartyServiceResponse getRelyingPartyService(
        @PathVariable("id") UUID relyingPartyServiceId
    ) {
        return v2ApiService.getRelyingPartyService(relyingPartyServiceId);
    }

    @Operation(summary = "Get credential issuer URLs for a service.")
    @GetMapping(path = "/services/{id}/credential-issuer-urls", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<RelyingPartyEntitlementResource> getCredentialIssuerUrls(
        @PathVariable("id") UUID serviceId
    ) {
        return v2ApiService.getCredentialIssuerUrls(serviceId);
    }

    @Operation(summary = "Update credential issuer URLs for a service.")
    @Audit(auditId = AUDIT_SERVICE_UPDATED)
    @PatchMapping(path = "/services/{id}/credential-issuer-urls", consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE)
    public List<RelyingPartyEntitlementResource> patchCredentialIssuerUrls(
        @PathVariable("id") UUID serviceId,
        @Valid @RequestBody List<@NotNull @Valid RelyingPartyEntitlementResource> request
    ) {
        return v2ApiService.patchCredentialIssuerUrls(serviceId, request);
    }

    @Operation(summary = "Change service roles and credential issuer URLs in one transaction.")
    @Audit(auditId = AUDIT_SERVICE_UPDATED)
    @PatchMapping(path = "/services/{id}/entitlements", consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE)
    public RelyingPartyServiceResponse patchServiceEntitlements(
        @PathVariable("id") UUID serviceId,
        @Valid @RequestBody RelyingPartyServiceEntitlementsRequest request
    ) {
        return v2ApiService.patchServiceEntitlements(serviceId, request);
    }

    @Operation(
        summary = "Search RelyingPartyServices",
        description = "Find services by organization, party, name and role."
    )
    @GetMapping(path = "/services", produces = MediaType.APPLICATION_JSON_VALUE)
    public PagedModel<RelyingPartyServiceResponse> searchRelyingPartyServices(
        @Parameter(description = "Owning RelyingParty identifier")
        @RequestParam(value = "partyId", required = false) UUID relyingPartyId,
        @Parameter(description = "Exact organization number")
        @Orgnr @RequestParam(required = false) String orgno,
        @Parameter(description = "Organization number, relying party name or service name")
        @RequestParam(required = false) String searchTerm,
        @Parameter(description = "Include services of revoked parties and services that are not active. "
            + "The default is true if partyId is set. Otherwise, the default is false.")
        @RequestParam(required = false) Boolean includeInactive,
        @Parameter(description = "Exclude organizations with synthetic organization numbers")
        @RequestParam(defaultValue = "false") boolean hideSyntheticOrgnos,
        @RequestParam(required = false) List<@NotBlank String> requiredEntitlements,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "25") int pageSize,
        @Parameter(description = "orgno, name, serviceTradeName (default), status, createdMs or lastUpdatedMs. "
            + "Status sorting uses revoked for services of revoked parties.")
        @RequestParam(required = false) String sort
    ) {
        boolean includeInactiveServices = includeInactive != null ? includeInactive : relyingPartyId != null;

        return new PagedModel<>(v2ApiService.searchRelyingPartyServices(
            relyingPartyId, orgno, searchTerm, includeInactiveServices, hideSyntheticOrgnos,
            requiredEntitlements, page, pageSize, sort));
    }

    @Operation(
        summary = "Replace editable service properties",
        description = "Replaces editable properties only; omitted optional properties are cleared and relations preserved."
    )
    @Audit(auditId = AUDIT_SERVICE_UPDATED)
    @PutMapping(path = "/services/{id}", consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE)
    public RelyingPartyServiceResponse updateRelyingPartyService(
        @PathVariable("id") UUID relyingPartyServiceId,
        @Valid @RequestBody RelyingPartyServiceRequest request
    ) {
        return v2ApiService.updateRelyingPartyService(relyingPartyServiceId, request);
    }

    @Operation(
        summary = "Update service basic information",
        description = "Updates service name, identifier, support URI, email and phone, including for inactive services."
    )
    @Audit(auditId = AUDIT_SERVICE_UPDATED)
    @PatchMapping(path = "/services/{id}", consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE)
    public RelyingPartyServiceResponse updateRelyingPartyServiceInformation(
        @PathVariable("id") UUID relyingPartyServiceId,
        @Valid @RequestBody RelyingPartyServiceInformationRequest request
    ) {
        return v2ApiService.updateRelyingPartyServiceInformation(relyingPartyServiceId, request);
    }

    @Operation(summary = "Create a RelyingPartyInstance")
    @Audit(auditId = AUDIT_RELYING_PARTY_INSTANCE_CREATED)
    @PostMapping(path = "/services/{serviceId}/instances", consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<RelyingPartyInstanceResponse> createRelyingPartyInstance(
        @Parameter(description = "Parent RelyingPartyService identifier")
        @PathVariable("serviceId") UUID relyingPartyServiceId,
        @Valid @RequestBody RelyingPartyInstanceRequest request
    ) {
        return ResponseEntity.ok(v2ApiService.createRelyingPartyInstance(relyingPartyServiceId, request));
    }

    @Operation(summary = "Get a RelyingPartyInstance")
    @GetMapping(path = "/instances/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    public RelyingPartyInstanceResponse getRelyingPartyInstance(
        @PathVariable("id") UUID relyingPartyInstanceId
    ) {
        return v2ApiService.getRelyingPartyInstance(relyingPartyInstanceId);
    }

    @Operation(
        summary = "List registration summaries for an organization",
        description = "Returns the organization's registrations with instance IDs, service names, roles, and creation and update timestamps."
    )
    @GetMapping(path = "/registrations", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<RegistrationSummaryResponse> getRegistrationsByOrgno(@RequestParam @NotBlank @Orgnr String orgno) {
        return v2ApiService.getRegistrationsByOrgno(orgno);
    }

    @Operation(
        summary = "Get registration details",
        description = "Returns the owning party and service identifiers, organization and service names, instance status, "
            + "entitlements with display names, attestations and certificates, including inactive registrations. "
            + "Certificate revocation status uses revocation_status. Returns 404 for an unknown instance."
    )
    @GetMapping(path = "/registrations/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    public RegistrationDetailsResponse getRegistrationDetails(
        @Parameter(description = "RelyingPartyInstance identifier")
        @PathVariable("id") UUID relyingPartyInstanceId
    ) {
        return v2ApiService.getRegistrationDetails(relyingPartyInstanceId);
    }

    @Operation(
        summary = "Search RelyingPartyInstances",
        description = "Finds registrations by organization, name, role and activity, optionally excluding synthetic organization numbers."
    )
    @GetMapping(path = "/instances", produces = MediaType.APPLICATION_JSON_VALUE)
    public PagedModel<RelyingPartyInstanceResponse> searchRelyingPartyInstances(
        @Parameter(description = "Optional RelyingPartyService identifier")
        @RequestParam(value = "serviceId", required = false) UUID relyingPartyServiceId,
        @Orgnr
        @RequestParam(required = false) String orgno,
        @RequestParam(required = false) String searchTerm,
        @RequestParam(defaultValue = "false") boolean includeInactive,
        @RequestParam(defaultValue = "false") boolean hideSyntheticOrgnos,
        @RequestParam(required = false) List<@NotBlank String> requiredEntitlements,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "25") int pageSize,
        @Parameter(description = "orgno, name, serviceTradeName, createdMs (default) or lastUpdatedMs")
        @RequestParam(required = false) String sort
    ) {
        return new PagedModel<>(v2ApiService.searchRelyingPartyInstances(
            relyingPartyServiceId, orgno, searchTerm, includeInactive, hideSyntheticOrgnos,
            requiredEntitlements, page, pageSize, sort));
    }

    @Operation(
        summary = "Replace editable RelyingPartyInstance properties",
        description = "Replaces entitlements and attestations only; parent, status and certificates are preserved."
    )
    @Audit(auditId = AUDIT_RELYING_PARTY_INSTANCE_UPDATED)
    @PutMapping(path = "/instances/{id}", consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE)
    public RelyingPartyInstanceResponse updateRelyingPartyInstance(
        @PathVariable("id") UUID relyingPartyInstanceId,
        @Valid @RequestBody RelyingPartyInstanceRequest request
    ) {
        return v2ApiService.updateRelyingPartyInstance(relyingPartyInstanceId, request);
    }

    @Operation(
        summary = "Change instance EAA data",
        description = "Changes the instance's EAA data."
    )
    @Audit(auditId = AUDIT_RELYING_PARTY_INSTANCE_UPDATED)
    @PatchMapping(path = "/instances/{id}/eaas", consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE)
    public RelyingPartyInstanceResponse updateRelyingPartyInstanceEaas(
        @PathVariable("id") UUID relyingPartyInstanceId,
        @Valid @RequestBody RelyingPartyEaasRequest request
    ) {
        return v2ApiService.updateRelyingPartyInstanceEaas(relyingPartyInstanceId, request);
    }

    @Operation(
        summary = "Change instance roles",
        description = "Changes the instance's roles and credential issuer URLs."
    )
    @Audit(auditId = AUDIT_RELYING_PARTY_INSTANCE_UPDATED)
    @PatchMapping(path = "/instances/{id}/entitlements", consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE)
    public RelyingPartyInstanceResponse updateRelyingPartyInstanceEntitlements(
        @PathVariable("id") UUID relyingPartyInstanceId,
        @Valid @RequestBody RelyingPartyEntitlementsRequest request
    ) {
        return v2ApiService.updateRelyingPartyInstanceEntitlements(relyingPartyInstanceId, request);
    }

    @Operation(summary = "List IntendedUse snapshots")
    @GetMapping(path = "/services/{serviceId}/intended-uses", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<IntendedUseResponse> getIntendedUses(
        @Parameter(description = "Owning RelyingPartyService identifier")
        @PathVariable("serviceId") UUID relyingPartyServiceId
    ) {
        return v2ApiService.getIntendedUses(relyingPartyServiceId);
    }

    @Operation(summary = "Create an IntendedUse snapshot")
    @Audit(auditId = AUDIT_INTENDED_USE_CREATED)
    @PostMapping(path = "/services/{serviceId}/intended-uses", consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<IntendedUseResponse> createIntendedUse(
        @Parameter(description = "Owning RelyingPartyService identifier")
        @PathVariable("serviceId") UUID relyingPartyServiceId,
        @Valid @RequestBody CreateIntendedUseRequest request
    ) {
        return ResponseEntity.ok(v2ApiService.createIntendedUse(relyingPartyServiceId, request));
    }

    @Operation(summary = "Replace an IntendedUse snapshot")
    @Audit(auditId = AUDIT_INTENDED_USE_REPLACED)
    @PostMapping(path = "/services/{serviceId}/intended-uses/{id}/replace",
        consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<IntendedUseReplacementResponse> replaceIntendedUse(
        @Parameter(description = "Owning RelyingPartyService identifier")
        @PathVariable("serviceId") UUID relyingPartyServiceId,
        @Parameter(description = "IntendedUse identifier to replace")
        @PathVariable UUID id,
        @Valid @RequestBody CreateIntendedUseRequest request
    ) {
        return ResponseEntity.ok(v2ApiService.replaceIntendedUse(relyingPartyServiceId, id, request));
    }

    @Operation(summary = "Revoke an IntendedUse snapshot")
    @Audit(auditId = AUDIT_INTENDED_USE_REVOKED)
    @PatchMapping(path = "/services/{serviceId}/intended-uses/{id}/revoke",
        produces = MediaType.APPLICATION_JSON_VALUE)
    public IntendedUseResponse revokeIntendedUse(
        @Parameter(description = "Owning RelyingPartyService identifier")
        @PathVariable("serviceId") UUID relyingPartyServiceId,
        @Parameter(description = "IntendedUse identifier to revoke")
        @PathVariable UUID id
    ) {
        return v2ApiService.revokeIntendedUse(relyingPartyServiceId, id);
    }

    @Operation(summary = "List entitlements")
    @GetMapping(path = "/entitlements", produces = MediaType.APPLICATION_JSON_VALUE)
    public EntitlementsResponse getEntitlements(
        @RequestParam(defaultValue = "false") boolean includeInactive
    ) {
        return v2ApiService.getEntitlements(includeInactive);
    }

    @Operation(summary = "List access certificates")
    @GetMapping(path = "/instances/{instanceId}/certificates/access",
        produces = MediaType.APPLICATION_JSON_VALUE)
    public CertificatesResponse getAccessCertificates(@PathVariable("instanceId") UUID relyingPartyInstanceId) {
        return v2ApiService.getAccessCertificates(relyingPartyInstanceId);
    }

    @Operation(summary = "List issuer certificates")
    @GetMapping(path = "/instances/{instanceId}/certificates/issuer",
        produces = MediaType.APPLICATION_JSON_VALUE)
    public CertificatesResponse getIssuerCertificates(@PathVariable("instanceId") UUID relyingPartyInstanceId) {
        return v2ApiService.getIssuerCertificates(relyingPartyInstanceId);
    }

    @Operation(summary = "Get an access certificate")
    @GetMapping(path = "/instances/{instanceId}/certificates/access/{certificateId}",
        produces = MediaType.APPLICATION_JSON_VALUE)
    public CertificateResponse getAccessCertificate(
        @PathVariable("instanceId") UUID relyingPartyInstanceId,
        @PathVariable UUID certificateId
    ) {
        return v2ApiService.getAccessCertificate(relyingPartyInstanceId, certificateId);
    }

    @Operation(summary = "Get an issuer certificate")
    @GetMapping(path = "/instances/{instanceId}/certificates/issuer/{certificateId}",
        produces = MediaType.APPLICATION_JSON_VALUE)
    public CertificateResponse getIssuerCertificate(
        @PathVariable("instanceId") UUID relyingPartyInstanceId,
        @PathVariable UUID certificateId
    ) {
        return v2ApiService.getIssuerCertificate(relyingPartyInstanceId, certificateId);
    }

    @Operation(summary = "Request an access certificate")
    @Audit(auditId = AUDIT_ACCESS_CERTIFICATE_CREATED)
    @PostMapping(path = "/instances/{instanceId}/certificates/access",
        consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public CertificateResponse requestAccessCertificate(
        @PathVariable("instanceId") UUID relyingPartyInstanceId,
        @Valid @RequestBody AccessCertificateRequest request
    ) {
        return v2ApiService.requestAccessCertificate(relyingPartyInstanceId, request);
    }

    @Operation(summary = "Request an issuer certificate")
    @Audit(auditId = AUDIT_ISSUER_CERTIFICATE_CREATED)
    @PostMapping(path = "/instances/{instanceId}/certificates/issuer",
        consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public CertificateResponse requestIssuerCertificate(
        @PathVariable("instanceId") UUID relyingPartyInstanceId,
        @Valid @RequestBody IssuerCertificateRequest request
    ) {
        return v2ApiService.requestIssuerCertificate(relyingPartyInstanceId, request);
    }

    @Operation(summary = "Revoke an access certificate")
    @Audit(auditId = AUDIT_ACCESS_CERTIFICATE_REVOKED)
    @PatchMapping(path = "/instances/{instanceId}/certificates/access/{certificateId}/revoke")
    public ResponseEntity<Void> revokeAccessCertificate(
        @PathVariable("instanceId") UUID relyingPartyInstanceId,
        @PathVariable UUID certificateId
    ) {
        v2ApiService.revokeAccessCertificate(relyingPartyInstanceId, certificateId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Revoke an issuer certificate")
    @Audit(auditId = AUDIT_ISSUER_CERTIFICATE_REVOKED)
    @PatchMapping(path = "/instances/{instanceId}/certificates/issuer/{certificateId}/revoke")
    public ResponseEntity<Void> revokeIssuerCertificate(
        @PathVariable("instanceId") UUID relyingPartyInstanceId,
        @PathVariable UUID certificateId
    ) {
        v2ApiService.revokeIssuerCertificate(relyingPartyInstanceId, certificateId);
        return ResponseEntity.noContent().build();
    }
}
