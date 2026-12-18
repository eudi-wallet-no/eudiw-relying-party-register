package no.idporten.eudiw.rp.admin.integrations.registerservice;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ServiceStatusTests {

    @ParameterizedTest
    @NullSource
    @EnumSource(value = ServiceStatus.class, names = "ACTIVE")
    @DisplayName("Should treat an inactive service as suspended when it is not revoked")
    void shouldTreatAnInactiveServiceAsSuspendedWhenItIsNotRevoked(ServiceStatus status) {
        var effectiveStatus = ServiceStatus.resolveServiceStatus(status, false, false);

        assertEquals(ServiceStatus.SUSPENDED, effectiveStatus);
    }
}
