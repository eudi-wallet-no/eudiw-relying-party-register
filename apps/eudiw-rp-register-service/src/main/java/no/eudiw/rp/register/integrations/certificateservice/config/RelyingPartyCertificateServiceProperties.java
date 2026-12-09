package no.eudiw.rp.register.integrations.certificateservice.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.Map;

@Validated
@ConfigurationProperties(prefix = "eudiw-rp-register-service.ca-service")
public record RelyingPartyCertificateServiceProperties(
        @Valid CaServiceApi caServiceApi,
        @NotEmpty String accessCertificateCaId,
        @Valid @NotEmpty Map<String, CAIntermediate> entitlements
) {
    @Validated
    public record CaServiceApi(
            @NotBlank String caServiceBaseUri,
            @NotBlank String apiKeyHeaderId,
            @NotBlank String apiKeyValue,
            @Min(0) long connectTimeoutMillis,
            @Min(0) long readTimeoutMillis
    ) {
    }
    @Validated
    public record CAIntermediate(
            @NotBlank String caIntermediateId,
            @NotBlank String certificateProfile
    ) {
    }

}
