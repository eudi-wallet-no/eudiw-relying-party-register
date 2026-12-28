package no.eudiw.rp.register.integrations.certificateservice;

import no.eudiw.rp.register.domain.certificates.X509CertificateConverter;
import no.eudiw.rp.register.exception.ErrorResponseException;
import no.eudiw.rp.register.exception.RegisterServiceExceptionHandler;
import no.eudiw.rp.register.exception.UnauthorizedRequestException;
import no.eudiw.rp.register.exception.UnrecognizedErrorResponseException;
import no.eudiw.rp.register.integrations.certificateservice.config.RelyingPartyCertificateServiceConfig;
import no.eudiw.rp.register.integrations.certificateservice.config.RelyingPartyCertificateServiceProperties;
import no.eudiw.rp.register.testdata.CertificatesGenerator;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.core.exc.StreamReadException;

import java.io.IOException;
import java.util.Collections;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.params.provider.Arguments.arguments;

class CertificateServiceClientTest {

    private MockWebServer server;
    private CertificateServiceClient client;

    @BeforeEach
    void setUp() throws IOException {
        server = new MockWebServer();
        server.start();
        var properties = new RelyingPartyCertificateServiceProperties(
            new RelyingPartyCertificateServiceProperties.CaServiceApi(
                server.url("/").toString().replaceAll("/$", ""), "X-API-KEY", "test-key",
            1000, 1000),
            "access-ca", Collections.emptyMap()
        );
        client = new CertificateServiceClient(new RelyingPartyCertificateServiceConfig(properties).caRestClient());
    }

    @AfterEach
    void tearDown() throws IOException {
        server.close();
    }

    @Test
    @DisplayName("Send revocation to the selected CA with the configured API key")
    void sendsRevocationToSelectedCaWithConfiguredApiKey() throws InterruptedException {
        server.enqueue(new MockResponse().setResponseCode(204));

        HttpStatusCode status = client.revokeCertificate("12345", 0, "issuer-ca");

        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertNotNull(request);
        assertEquals(HttpStatus.NO_CONTENT, status);
        assertEquals("PUT", request.getMethod());
        assertEquals("/v1/internal/revoke/issuer-ca", request.getPath());
        assertEquals("test-key", request.getHeader("X-API-KEY"));
        JsonNode body = new ObjectMapper().readTree(request.getBody().readUtf8());
        assertEquals("12345", body.get("serial_number").stringValue());
        assertEquals(0, body.get("reason").asInt());
    }

    @Test
    @DisplayName("Should encode a leading slash in the CA ID when issuing a certificate")
    void encodesLeadingSlashInCaIdWhenIssuingCertificate() throws InterruptedException {
        server.enqueue(new MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", "application/x-pem-file")
            .setBody(X509CertificateConverter.convert(CertificatesGenerator.generateX509Certificate())));

        client.requestCertificate(
            CertificatesGenerator.generatePKCS10Csr(), "123456789", "Party", "Service", "/attacker.example", "pid");

        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertNotNull(request);
        assertEquals("POST", request.getMethod());
        assertEquals("/v1/internal/issue/%2Fattacker.example/pid", request.getPath());
        var requestUrl = Objects.requireNonNull(request.getRequestUrl());
        assertEquals(server.url("/").host(), requestUrl.host());
        assertEquals(server.url("/").port(), requestUrl.port());
    }

    @Test
    @DisplayName("Should omit the profile when issuing an access certificate from the access CA")
    void shouldOmitProfileWhenIssuingAccessCertificateFromTheAccessCa() throws InterruptedException {
        server.enqueue(new MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", "application/x-pem-file")
            .setBody(X509CertificateConverter.convert(CertificatesGenerator.generateX509Certificate())));

        client.requestCertificate(
            CertificatesGenerator.generatePKCS10Csr(), "123456789", "Party", "Service", "access2", null);

        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertNotNull(request);
        assertEquals("POST", request.getMethod());
        assertEquals("/v1/internal/issue/access2", request.getPath());
    }

    @Test
    @DisplayName("Should encode a leading slash in the CA ID when revoking a certificate")
    void encodesLeadingSlashInCaIdWhenRevokingCertificate() throws InterruptedException {
        server.enqueue(new MockResponse().setResponseCode(204));

        HttpStatusCode status = client.revokeCertificate("12345", 0, "/attacker.example");

        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertNotNull(request);
        assertEquals(HttpStatus.NO_CONTENT, status);
        assertEquals("PUT", request.getMethod());
        assertEquals("/v1/internal/revoke/%2Fattacker.example", request.getPath());
        var requestUrl = Objects.requireNonNull(request.getRequestUrl());
        assertEquals(server.url("/").host(), requestUrl.host());
        assertEquals(server.url("/").port(), requestUrl.port());
    }

    @ParameterizedTest
    @DisplayName("Preserve external error types")
    @MethodSource("errorResponses")
    void preservesExternalErrorTypes(int status, String body, Class<? extends Exception> errorType) {
        server.enqueue(new MockResponse()
            .setResponseCode(status)
            .setHeader("Content-Type", "application/json")
            .setBody(body));

        assertThrows(errorType, () -> client.revokeCertificate("12345", 0, "issuer-ca"));
    }

    @Test
    @DisplayName("Should reject a non-error status when the CA response is not successful")
    void shouldRejectANonErrorStatusWhenTheCaResponseIsNotSuccessful() {
        server.enqueue(new MockResponse().setResponseCode(304));

        assertThrows(UnrecognizedErrorResponseException.class,
            () -> client.revokeCertificate("12345", 0, "issuer-ca"));
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    @DisplayName("Should log the CA error description and return a generic error when certificate issuance fails")
    void shouldLogTheCaErrorDescriptionAndReturnAGenericErrorWhenCertificateIssuanceFails(CapturedOutput output) {
        String description = "Unknown certificate profile. Available profiles: [eaa_issuer, pid_issuer] (trace_id = 123)";
        server.enqueue(new MockResponse()
            .setResponseCode(400)
            .setHeader("Content-Type", "application/json")
            .setBody("""
                {"error":"invalid_request","error_description":"%s"}
                """.formatted(description)));

        ErrorResponseException exception = assertThrows(ErrorResponseException.class,
            () -> client.requestCertificate(
                CertificatesGenerator.generatePKCS10Csr(), "123456789", "Party", "Service", "eudi_issuer2", "unknown"));

        assertTrue(exception.getMessage().contains("invalid_request"));
        assertEquals(description, exception.getLogMessage());

        var response = new RegisterServiceExceptionHandler().handleErrorResponseException(exception);
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals("server_error", response.getBody().error());
        assertEquals("Request rejected by external service", response.getBody().errorDescription());
        assertTrue(output.getOut().contains(description));
    }

    private static Stream<Arguments> errorResponses() {
        return Stream.of(
            arguments(401, "", UnauthorizedRequestException.class),
            arguments(400, "{\"error\":\"invalid_request\"}", ErrorResponseException.class),
            arguments(500, "not-json", StreamReadException.class)
        );
    }
}
