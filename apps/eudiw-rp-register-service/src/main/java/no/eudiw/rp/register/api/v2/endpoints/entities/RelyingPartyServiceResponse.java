package no.eudiw.rp.register.api.v2.endpoints.entities;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import no.eudiw.rp.register.api.v2.resource.MultiLangStringResource;
import no.eudiw.rp.register.api.v2.resource.ProvidedAttestationResource;
import no.eudiw.rp.register.api.v2.resource.RelyingPartyEntitlementResource;
import no.eudiw.rp.register.api.v2.resource.ServiceReferenceResource;
import no.eudiw.rp.register.domain.IntendedUse;
import no.eudiw.rp.register.domain.MultiLangString;
import no.eudiw.rp.register.domain.WalletRelyingParty;
import no.eudiw.rp.register.domain.WalletRelyingPartyService;
import no.eudiw.rp.register.domain.relyingparty.RelyingPartyInstance;

import java.util.List;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.ALWAYS)
public record RelyingPartyServiceResponse(
    UUID id,
    @JsonProperty("partyId") UUID relyingPartyId,
    String orgno,
    String organizationName,
    boolean partyRevoked,
    String serviceTradeName,
    String serviceIdentifier,
    @JsonProperty("supportURI") String supportUri,
    String email,
    String phone,
    List<@Valid MultiLangStringResource> srvDescription,
    List<String> entitlements,
    List<String> subEntitlements,
    List<@Valid RelyingPartyEntitlementResource> credentialIssuerUrls,
    List<@Valid ProvidedAttestationResource> providesAttestations,
    List<@Valid ServiceReferenceResource> usesIntermediaries,
    @JsonProperty("isIntermediary") boolean isIntermediary,
    List<ServiceReferenceResource> servedWRPServices,
    boolean active,
    long createdMs,
    long lastUpdatedMs,
    @JsonProperty("instanceIds") List<UUID> relyingPartyInstanceIds,
    List<UUID> intendedUseIds,
    String status
) {
    public static RelyingPartyServiceResponse from(WalletRelyingPartyService relyingPartyService) {
        WalletRelyingParty relyingParty = relyingPartyService.getWalletRelyingParty();

        return new RelyingPartyServiceResponse(
            relyingPartyService.getId(),
            relyingParty.getId(),
            relyingParty.getOrgno(),
            relyingParty.getName(),
            !relyingParty.isUsable(),
            relyingPartyService.getServiceTradeName(),
            relyingPartyService.getServiceIdentifier(),
            relyingPartyService.getSupportUri(),
            relyingPartyService.getEmail(),
            relyingPartyService.getPhone(),
            toMultiLangStringResource(relyingPartyService.getSrvDescription()),
            relyingPartyService.getEntitlements(),
            relyingPartyService.getSubEntitlements(),
            toCredentialIssuerUrls(relyingPartyService),
            relyingPartyService.getProvidesAttestations().stream()
                .map(item -> new ProvidedAttestationResource(item.format(), item.type()))
                .toList(),
            relyingPartyService.getUsesIntermediaries().stream()
                .map(ServiceReferenceResource::from)
                .toList(),
            relyingPartyService.isIntermediary(),
            relyingPartyService.getServedWRPServices().stream().map(ServiceReferenceResource::from).toList(),
            relyingPartyService.isActive(),
            relyingPartyService.getCreatedMs(),
            relyingPartyService.getLastUpdatedMs(),
            relyingPartyService.getRelyingPartyInstances().stream().map(RelyingPartyInstance::getId).toList(),
            relyingPartyService.getIntendedUses().stream().map(IntendedUse::getId).toList(),
            relyingPartyService.getStatus()
        );
    }

    private static List<RelyingPartyEntitlementResource> toCredentialIssuerUrls(
        WalletRelyingPartyService relyingPartyService) {
        return relyingPartyService.getEntitlements().stream()
            .map(entitlement -> new RelyingPartyEntitlementResource(
                entitlement, relyingPartyService.getCredentialIssuerUrl(entitlement)))
            .toList();
    }

    private static List<MultiLangStringResource> toMultiLangStringResource(List<MultiLangString> values) {
        if (values == null) {
            return null;
        }

        return values.stream()
            .map(item -> new MultiLangStringResource(item.lang(), item.content()))
            .toList();
    }
}
