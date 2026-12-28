package no.idporten.eudiw.trustlist.web;


import lombok.extern.slf4j.Slf4j;
import no.idporten.eudiw.trustlist.TestDataGenerator;
import no.idporten.eudiw.trustlist.config.Trustlist602Properties;
import no.idporten.eudiw.trustlist.etsi119602.pojo.LoTE;
import no.idporten.eudiw.trustlist.service.Trustlist602Service;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static no.idporten.eudiw.trustlist.config.Trustlist602Properties.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Slf4j
@DisplayName("When using a 602 controller")
@AutoConfigureMockMvc
@ActiveProfiles("junit")
@TestPropertySource(properties = {
        "trustlist-service.tsl602.tsl-aca.scheme-information.list-issue-date-time=2020-01-01T00:00:00Z",
        "trustlist-service.tsl602.tsl-pid.scheme-information.list-issue-date-time=2020-01-02T00:00:00Z",
        "trustlist-service.tsl602.tsl-wallet.scheme-information.list-issue-date-time=2020-01-03T00:00:00Z"
})
@SpringBootTest
public class Trustlist602ControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private Trustlist602Properties properties;

    @MockitoBean
    private Trustlist602Service service;

    @ParameterizedTest
    @ValueSource(strings = {TSL_ACA, TSL_PID, TSL_WALLET})
    @DisplayName("When GETTING LoTE then return as JSON with ListAndSchemeInformation with content")
    void testAcaControllerReturnsLoTE(String trustlist) throws Exception {

        LoTE lote = TestDataGenerator.createLoTETrustlist();
        when(service.getTrustlistAsLoTE(trustlist)).thenReturn(lote);

        mockMvc.perform(get(properties.tsl602().get(trustlist).path()))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON_VALUE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").exists())
                .andExpect(jsonPath("$.LoTE.ListAndSchemeInformation.LoTEType").value(lote.getListAndSchemeInformation().getLoTEType().toString()))
                .andExpect(jsonPath("$.LoTE.ListAndSchemeInformation.SchemeTerritory").value(lote.getListAndSchemeInformation().getSchemeTerritory()));

        verify(service, times(1)).getTrustlistAsLoTE(eq(trustlist));

    }

    @ParameterizedTest
    @ValueSource(strings = {TSL_ACA, TSL_PID, TSL_WALLET})
    @DisplayName("When GETTING signed trustlist then return JWS with content and default mediatype='application/jose+json'")
    void testACAControllerReturnsSignedTrustlist(String trustlist) throws Exception {

        when(service.getSignedTrustlist(trustlist)).thenReturn("test");

        mockMvc.perform(get(properties.tsl602().get(trustlist).path() + ".jws"))
                .andExpect(content().contentType(TrustlistMediaTypes.APPLICATION_JOSE_JSON))
                .andExpect(status().isOk())
                .andExpect(content().string("test"))
                .andExpect(header().exists("Last-Modified"));
    }

    @ParameterizedTest
    @ValueSource(strings = {TSL_ACA, TSL_PID, TSL_WALLET})
    @DisplayName("When GETTING signed trustlist for mediatype='application/vnd.lote+json' then return JWS with content and same media type")
    void testACAControllerReturnsSignedTrustlistForCustomMediatype(String trustlist) throws Exception {

        when(service.getSignedTrustlist(trustlist)).thenReturn("test");

        mockMvc.perform(get(properties.tsl602().get(trustlist).path() + ".jws").accept(TrustlistMediaTypes.APPLICATION_VND_LOTE_JSON))
                .andExpect(content().contentType(TrustlistMediaTypes.APPLICATION_VND_LOTE_JSON))
                .andExpect(status().isOk())
                .andExpect(content().string("test"))
                .andExpect(header().exists("Last-Modified"));
    }

    @ParameterizedTest
    @ValueSource(strings = {TSL_ACA, TSL_PID, TSL_WALLET})
    @DisplayName("When GETTING signed trustlist then Cache-Control max-age is at most 4 hours and ETag is returned")
    void testCacheHeadersOnSignedTrustlist(String trustlist) throws Exception {

        when(service.getSignedTrustlist(trustlist)).thenReturn("test");

        mockMvc.perform(get(properties.tsl602().get(trustlist).path() + ".jws"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "max-age=14400, must-revalidate"))
                .andExpect(header().exists("ETag"))
                .andExpect(header().dateValue("Last-Modified", properties.tsl602().get(trustlist)
                        .schemeInformation().listIssueDateTime().toInstant().toEpochMilli()));
    }

    @ParameterizedTest
    @ValueSource(strings = {TSL_ACA, TSL_PID, TSL_WALLET})
    @DisplayName("When GETTING signed trustlist with matching If-None-Match then return 304 Not Modified")
    void testNotModifiedOnSignedTrustlist(String trustlist) throws Exception {

        when(service.getSignedTrustlist(trustlist)).thenReturn("test");
        String path = properties.tsl602().get(trustlist).path() + ".jws";

        String eTag = mockMvc.perform(get(path))
                .andExpect(status().isOk())
                .andReturn().getResponse().getHeader("ETag");

        mockMvc.perform(get(path).header("If-None-Match", eTag))
                .andExpect(status().isNotModified())
                .andExpect(header().string("ETag", eTag))
                .andExpect(header().string("Cache-Control", "max-age=14400, must-revalidate"));
    }

    @ParameterizedTest
    @ValueSource(strings = {TSL_ACA, TSL_PID, TSL_WALLET})
    @DisplayName("When GETTING LoTE as JSON then Cache-Control and ETag are returned")
    void testCacheHeadersOnLoTEJson(String trustlist) throws Exception {

        when(service.getTrustlistAsLoTE(trustlist)).thenReturn(TestDataGenerator.createLoTETrustlist());

        mockMvc.perform(get(properties.tsl602().get(trustlist).path()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "max-age=14400, must-revalidate"))
                .andExpect(header().exists("ETag"));
    }

    @ParameterizedTest
    @ValueSource(strings = {TSL_ACA, TSL_PID, TSL_WALLET})
    @DisplayName("When the trustlist URL returns an error then the error response is not cacheable by Cache-Control")
    void testNoCacheControlOnErrorResponses(String trustlist) throws Exception {
        String path = properties.tsl602().get(trustlist).path();

        // 406 Not Acceptable
        mockMvc.perform(get(path + ".jws").accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotAcceptable())
                .andExpect(header().doesNotExist("Cache-Control"))
                .andExpect(header().doesNotExist("ETag"));

        // 405 Method Not Allowed
        mockMvc.perform(post(path + ".jws"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().doesNotExist("Cache-Control"));

        // 503 from the application
        when(service.getSignedTrustlist(trustlist)).thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE));
        mockMvc.perform(get(path + ".jws"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().doesNotExist("Cache-Control"));
    }

    @org.junit.jupiter.api.Test
    @DisplayName("When requesting other pages then no Cache-Control is added")
    void testNoCacheControlOnOtherPages() throws Exception {
        mockMvc.perform(get("/").accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Cache-Control"));

        mockMvc.perform(get("/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(header().doesNotExist("Cache-Control"));
    }

    @ParameterizedTest
    @ValueSource(strings = {TSL_ACA, TSL_PID, TSL_WALLET})
    @DisplayName("When GETTING signed trustlist then Vary: Accept is set since media type depends on Accept")
    void testVaryAcceptOnSignedTrustlist(String trustlist) throws Exception {

        when(service.getSignedTrustlist(trustlist)).thenReturn("test");
        String path = properties.tsl602().get(trustlist).path() + ".jws";

        mockMvc.perform(get(path))
                .andExpect(status().isOk())
                .andExpect(header().stringValues("Vary", org.hamcrest.Matchers.hasItem("Accept")))
                .andExpect(content().contentType(TrustlistMediaTypes.APPLICATION_JOSE_JSON));

        mockMvc.perform(get(path).accept(TrustlistMediaTypes.APPLICATION_VND_LOTE_JSON))
                .andExpect(status().isOk())
                .andExpect(header().stringValues("Vary", org.hamcrest.Matchers.hasItem("Accept")))
                .andExpect(content().contentType(TrustlistMediaTypes.APPLICATION_VND_LOTE_JSON));
    }
}
