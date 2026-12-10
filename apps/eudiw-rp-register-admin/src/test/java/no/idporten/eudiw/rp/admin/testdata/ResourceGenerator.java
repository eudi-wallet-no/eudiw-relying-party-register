package no.idporten.eudiw.rp.admin.testdata;

import no.idporten.eudiw.rp.admin.entitlements.Entitlements;
import no.idporten.eudiw.rp.admin.web.form.SearchForm;
import no.idporten.eudiw.rp.admin.web.resource.*;
import no.idporten.eudiw.rp.admin.web.resource.certificates.RelyingPartyCertificateResource;
import no.idporten.eudiw.rp.admin.web.resource.certificates.RelyingPartyCsrResource;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public class ResourceGenerator extends TestDataGenerator {

    public static List<RelyingPartyEntitlementResource> sampleRelyingPartyEntitlementResources() {
        return sampleEntitlements(rng.nextInt(1, 4))
            .stream()
            .map(e -> {
                boolean hasIssuerUrl = Entitlements.isIssuerEntitlement(e) && rng.nextFloat() >= 0.3;
                return new RelyingPartyEntitlementResource(e, e, hasIssuerUrl ? generateIssuerUrl() : null);
            })
            .toList();
    }

    public static RelyingPartyEaaResource generateRelyingPartyEaaResource() {
        return new RelyingPartyEaaResource(
            generateRandomString(5, 20),
            generateRandomString(5, 20)
        );
    }

    public static RelyingPartyResource sampleRelyingPartyResource() {
        long timestamp = Instant.parse("2026-01-01T00:00:00Z").toEpochMilli();

        return new RelyingPartyResource(
            new UUID(0, 1),
            "991825827",
            "Test service",
            "Test organization",
            false,
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            timestamp,
            timestamp,
            null,
            null,
            null,
            List.of(),
            new UUID(0, 2),
            new UUID(0, 3)
        );
    }

    public static RelyingPartyResource generateRelyingPartyResource() {
        String orgno = generateValidOrgno();
        String tradeName = generateName();
        List<RelyingPartyEntitlementResource> entitlements = sampleRelyingPartyEntitlementResources();
        List<RelyingPartyEaaResource> eaas = generateListBy(ResourceGenerator::generateRelyingPartyEaaResource);
        long timeNow = Instant.now().toEpochMilli();
        return new RelyingPartyResource(
            UUID.randomUUID(),
            orgno,
            tradeName,
            "Legal-entity-" + orgno,
            rng.nextBoolean(),
            entitlements,
            eaas,
            List.of(),
            List.of(),
            timeNow,
            timeNow,
            null,
            null,
            null,
            List.of(),
            UUID.randomUUID(),
            UUID.randomUUID()
        );
    }
    public static List<RelyingPartyResource> generateRelyingPartiesResource() {
        return generateListBy(ResourceGenerator::generateRelyingPartyResource);
    }

    public static SearchForm generateSearchForm() {
        SearchForm searchForm = new SearchForm();
        searchForm.setSearchTerm(generateName());
        searchForm.setIncludeInactive(generateBoolean());
        return searchForm;
    }

    public static RelyingPartyCertificateResource generateCertificateResource() {
        String entitlement = sampleEntitlements(1).getFirst();
        boolean isIssuerEntitlement = Entitlements.isIssuerEntitlement(entitlement);
        return new RelyingPartyCertificateResource(
            CertificatesGenerator.generateX509Certificate(),
            UUID.randomUUID(),
            isIssuerEntitlement ? entitlement : null,
            -1
        );
    }

    public static RelyingPartyCsrResource generateCsrResource() throws Exception {
        return new RelyingPartyCsrResource(CertificatesGenerator.generatePKCS10Csr());
    }

    public static PagedResponse<RelyingPartyResource> generatePageResponse(List<RelyingPartyResource> content) {
        return new PagedResponse<>(
            content,
            new PagedResponse.PageMetadata(
                content.size(), 0, content.size(), 1
            )
        );
    }
}
