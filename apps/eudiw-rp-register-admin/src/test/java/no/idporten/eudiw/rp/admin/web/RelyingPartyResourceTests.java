package no.idporten.eudiw.rp.admin.web;

import no.idporten.eudiw.rp.admin.testdata.ResourceGenerator;
import no.idporten.eudiw.rp.admin.web.resource.RelyingPartyResource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RelyingPartyResourceTests {

    @Test
    @DisplayName("Should place active IntendedUses before revoked IntendedUses and preserve order within each group")
    void shouldPlaceActiveIntendedUsesBeforeRevokedIntendedUsesAndPreserveOrderWithinEachGroup() {
        var revokedFirst = generateIntendedUse(1, "2026-01-03");
        var activeFirst = generateIntendedUse(2, null);
        var revokedSecond = generateIntendedUse(3, "2026-01-02");
        var activeSecond = generateIntendedUse(4, null);
        var registration = ResourceGenerator.sampleRelyingPartyResource()
            .withIntendedUses(List.of(revokedFirst, activeFirst, revokedSecond, activeSecond));

        var displayedIds = registration.getIntendedUsesForDisplay().stream()
            .map(RelyingPartyResource.IntendedUseDetails::id).toList();

        assertEquals(List.of(activeFirst.id(), activeSecond.id(), revokedFirst.id(), revokedSecond.id()), displayedIds);
    }

    private RelyingPartyResource.IntendedUseDetails generateIntendedUse(long id, String revokedAt) {
        return new RelyingPartyResource.IntendedUseDetails(new UUID(0, id), "urn:test:use-" + id,
            "2026-01-01", revokedAt, List.of(), List.of(), List.of());
    }
}
