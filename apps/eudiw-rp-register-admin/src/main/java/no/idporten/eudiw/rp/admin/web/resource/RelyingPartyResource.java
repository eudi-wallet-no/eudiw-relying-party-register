package no.idporten.eudiw.rp.admin.web.resource;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.With;
import no.idporten.eudiw.rp.admin.entitlements.Entitlements;
import no.idporten.eudiw.rp.admin.integrations.registerservice.ServiceStatus;
import no.idporten.eudiw.rp.admin.web.resource.certificates.RelyingPartyCertificateResource;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@With
@JsonIgnoreProperties(ignoreUnknown = true)
public record RelyingPartyResource(

    @JsonProperty(value = "id", required = true)
    UUID id,

    @JsonProperty(value = "org_nr", required = true)
    String orgno,

    @JsonProperty(value = "name", required = true)
    String tradeName,

    @JsonProperty(value = "org_name", required = true)
    String orgName,

    @JsonProperty(value = "public_sector", required = true)
    boolean publicSector,

    @JsonProperty(value = "relying_party_entitlements", required = true)
    List<RelyingPartyEntitlementResource> relyingPartyEntitlements,

    @JsonProperty(value = "relying_party_eaas", required = true)
    List<RelyingPartyEaaResource> relyingPartyEaas,

    @JsonProperty(value = "access_certificates", required = true)
    List<RelyingPartyCertificateResource> accessCertificates,

    @JsonProperty(value = "issuer_certificates", required = true)
    List<RelyingPartyCertificateResource> issuerCertificates,

    @JsonProperty(value = "created_ms", required = true)
    long createdMs,

    @JsonProperty(value = "last_updated_ms", required = true)
    long lastUpdatedMs,

    @JsonProperty("revokedAt")
    String revokedAt,

    @JsonProperty("relying_party")
    RelyingPartyDetails relyingParty,

    @JsonProperty("relying_party_service")
    RelyingPartyServiceDetails relyingPartyService,

    @JsonProperty("intended_uses")
    List<IntendedUseDetails> intendedUses,

    @JsonProperty("relying_party_id")
    UUID relyingPartyId,

    @JsonProperty("relying_party_service_id")
    UUID relyingPartyServiceId
) {

    /**
     * The registration is revoked. The top-level {@code revokedAt} is the relying-party instance's revocation date.
     */
    public boolean revoked() {
        return revokedAt != null;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RelyingPartyDetails(
        String tradeName,
        String country,
        String providerType,
        LegalPersonDetails legalPerson,
        List<IdentifierDetails> identifier,
        List<PolicyDetails> policy,
        List<String> postalAddress,
        List<String> email,
        List<String> phone,
        @JsonProperty("infoURI") List<String> infoUri,
        List<String> x5c,
        SupervisoryAuthorityDetails supervisoryAuthority,
        @JsonProperty("registryURI") String registryUri,
        String revokedAt
    ) {

        public boolean revoked() {
            return revokedAt != null;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SupervisoryAuthorityDetails(
        String name,
        String country,
        List<String> phone,
        List<String> email,
        @JsonProperty("formURI") List<String> formUri
    ) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LegalPersonDetails(
        List<String> legalName,
        List<LawDetails> establishedByLaw
    ) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LawDetails(String legislativeIdentifier, String legalBasis) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record IdentifierDetails(String type, String identifier) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PolicyDetails(
        String type,
        @JsonProperty("policyURI") String policyUri
    ) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RelyingPartyServiceDetails(
        String serviceIdentifier,
        List<MultiLangStringDetails> srvDescription,
        @JsonProperty("supportURI") String supportUri,
        String email,
        String phone,
        List<String> subEntitlements,
        List<ProvidedAttestationDetails> providesAttestations,
        @JsonProperty("isIntermediary") boolean isIntermediary,
        List<ServiceReferenceDetails> usesIntermediaries,
        List<ServiceReferenceDetails> servedWRPServices,
        ServiceStatus status
    ) {

        public boolean isActive() {
            return status == ServiceStatus.ACTIVE;
        }

        public boolean revoked() {
            return status == ServiceStatus.REVOKED;
        }

        public ServiceStatus effectiveStatus(boolean relyingPartyRevoked) {
            return ServiceStatus.resolveServiceStatus(status, true, relyingPartyRevoked);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MultiLangStringDetails(String lang, String content) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProvidedAttestationDetails(String format, String type) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ServiceReferenceDetails(
        List<IdentifierDetails> identifier,
        String serviceIdentifier,
        @JsonProperty("registryURI") String registryUri
    ) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record IntendedUseDetails(
        UUID id,
        String intendedUseIdentifier,
        String createdAt,
        String revokedAt,
        List<MultiLangStringDetails> purpose,
        List<PolicyDetails> privacyPolicy,
        List<CredentialDetails> credentials
    ) {
        public boolean revoked() {
            return revokedAt != null;
        }

        @JsonIgnore
        public String getDisplayLabel() {
            String credentialNames = credentials == null ? "" : credentials.stream()
                .map(CredentialDetails::displayName)
                .filter(name -> name != null && !name.isBlank())
                .collect(Collectors.joining(", "));

            return credentialNames.isEmpty() ? intendedUseIdentifier : credentialNames;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CredentialDetails(
        String format,
        Map<String, Object> meta,
        List<Map<String, Object>> claims,
        String displayName
    ) { }

    @JsonIgnore
    public ServiceStatus effectiveStatus() {
        boolean relyingPartyRevoked = relyingParty != null && relyingParty.revokedAt() != null;
        var serviceStatus = relyingPartyService == null
            ? ServiceStatus.resolveServiceStatus(null, true, relyingPartyRevoked)
            : relyingPartyService.effectiveStatus(relyingPartyRevoked);

        return serviceStatus.resolveInstanceStatus(revokedAt == null);
    }

    @JsonIgnore
    public List<IntendedUseDetails> getIntendedUsesForDisplay() {
        return intendedUses == null ? List.of() : intendedUses.stream()
            .sorted(Comparator.comparing(IntendedUseDetails::revoked))
            .toList();
    }

    @JsonIgnore
    public List<RelyingPartyEntitlementResource> getIssuerEntitlements() {
        return relyingPartyEntitlements.stream()
            .filter(Entitlements::isIssuerEntitlement)
            .toList();
    }

    public boolean hasIssuerEntitlements() {
        return this.relyingPartyEntitlements()
                   .stream()
                   .anyMatch(Entitlements::isIssuerEntitlement);
    }
}
