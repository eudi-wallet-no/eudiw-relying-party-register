package no.eudiw.rp.register.integrations.certificateservice;

import com.fasterxml.jackson.annotation.JsonProperty;
import tools.jackson.databind.ObjectMapper;
import no.eudiw.rp.register.exception.ErrorResponseException;
import no.eudiw.rp.register.exception.UnauthorizedRequestException;
import no.eudiw.rp.register.exception.UnrecognizedErrorResponseException;
import no.eudiw.rp.register.exception.RegisterServiceException;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.RestClient;

import java.io.IOException;

public class RelyingPartyCertificateServiceResponseErrorHandler
    implements RestClient.ResponseSpec.ErrorHandler {
    @Override
    public void handle(HttpRequest request, ClientHttpResponse response)
        throws RegisterServiceException {

        try {
            if (response.getStatusCode().isSameCodeAs(HttpStatusCode.valueOf(401))) {
                throw new UnauthorizedRequestException();
            }
            if (!response.getStatusCode().isError()) {
                throw new UnrecognizedErrorResponseException(
                    "Unexpected HTTP status code in CA service non-success response");
            }
            CaServiceErrorResponse errorResource =
                new ObjectMapper().readValue(
                    response.getBody(), CaServiceErrorResponse.class);
            String errorMsg =
                "Bad request. CA-service error response: " + errorResource.error() +" for uri: " + request.getURI();
            throw new ErrorResponseException(errorMsg, errorResource.errorDescription());
        } catch (IOException e) {
            throw new UnrecognizedErrorResponseException("Unrecognized error response from CA service", e);
        }
    }

    record CaServiceErrorResponse(@JsonProperty("error") String error, @JsonProperty("error_description") String errorDescription) { }
}
