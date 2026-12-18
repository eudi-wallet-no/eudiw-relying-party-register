package no.idporten.eudiw.rp.admin.web.resource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

@DisplayName("Intended use labels")
class IntendedUseDetailsTest {

    @Test
    @DisplayName("Should distinguish intended uses with different purposes and the same credentials")
    void shouldDistinguishIntendedUsesWithDifferentPurposesAndTheSameCredentials() {
        var identity = intendedUse(List.of(new RelyingPartyResource.MultiLangStringDetails("en", "Verify identity")));
        var age = intendedUse(List.of(new RelyingPartyResource.MultiLangStringDetails("en", "Verify age")));

        assertEquals("Verify identity", identity.getDisplayLabel());
        assertEquals("Verify age", age.getDisplayLabel());
    }

    @Test
    @DisplayName("Should show distinct purpose texts without empty values or surrounding spaces")
    void shouldShowDistinctPurposeTextsWithoutEmptyValuesOrSurroundingSpaces() {
        var intendedUse = intendedUse(List.of(
            new RelyingPartyResource.MultiLangStringDetails("en", " Verify age "),
            new RelyingPartyResource.MultiLangStringDetails("nb", "Kontroller alder"),
            new RelyingPartyResource.MultiLangStringDetails("nn", "Kontroller alder"),
            new RelyingPartyResource.MultiLangStringDetails("de", " "),
            new RelyingPartyResource.MultiLangStringDetails("fr", null)));

        assertEquals("Verify age, Kontroller alder", intendedUse.getDisplayLabel());
    }

    @ParameterizedTest
    @MethodSource("missingPurposeTexts")
    @DisplayName("Should fall back to the intended-use identifier when purpose text is missing")
    void shouldFallBackToTheIntendedUseIdentifierWhenPurposeTextIsMissing(
        List<RelyingPartyResource.MultiLangStringDetails> purpose
    ) {
        assertEquals("pid-verification", intendedUse(purpose).getDisplayLabel());
    }

    private static Stream<List<RelyingPartyResource.MultiLangStringDetails>> missingPurposeTexts() {
        return Stream.of(null, List.of(), List.of(
            new RelyingPartyResource.MultiLangStringDetails("en", " "),
            new RelyingPartyResource.MultiLangStringDetails("nb", null)));
    }

    private static RelyingPartyResource.IntendedUseDetails intendedUse(
        List<RelyingPartyResource.MultiLangStringDetails> purpose
    ) {
        var credential = new RelyingPartyResource.CredentialDetails(
            "dc+sd-jwt", Map.of("vct_values", List.of("urn:example:pid")), List.of(), "Personal ID");

        return new RelyingPartyResource.IntendedUseDetails(
            UUID.randomUUID(), "pid-verification", null, null, purpose, List.of(), List.of(credential));
    }
}
