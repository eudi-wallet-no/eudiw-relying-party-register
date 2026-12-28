package no.idporten.eudiw.rp.admin.web;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.util.DigestUtils;
import org.springframework.web.servlet.resource.ResourceUrlProvider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.thymeleaf.enabled=true")
@ActiveProfiles("junit")
@AutoConfigureMockMvc
class StaticResourceVersioningTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ResourceUrlProvider resourceUrlProvider;

    @ParameterizedTest
    @ValueSource(strings = {
        "/designsystemet/components.css", "/designsystemet/digdir.css", "/css/styles.css", "/css/simple_tabs.css",
        "/css/search_noscript.css",
        "/js/header.js", "/js/search.js", "/js/simple_tabs.js", "/js/confirm_revocation.js",
        "/inter/InterVariable.woff2", "/favicon.ico"
    })
    @DisplayName("Serve content-hashed resources without authentication")
    void servesContentHashedResourcesWithoutAuthentication(String path) throws Exception {
        byte[] bytes = new ClassPathResource("static" + path).getContentAsByteArray();
        String hash = DigestUtils.md5DigestAsHex(bytes);
        int extension = path.lastIndexOf('.');
        String expectedUrl = path.substring(0, extension) + "-" + hash + path.substring(extension);

        assertThat(resourceUrlProvider.getForLookupPath(path)).isEqualTo(expectedUrl);
        mockMvc.perform(get(expectedUrl))
            .andExpect(status().isOk())
            .andExpect(content().bytes(bytes));
        mockMvc.perform(get(path))
            .andExpect(status().isOk())
            .andExpect(content().bytes(bytes));
    }

    @Test
    @DisplayName("Render versioned resources with the context path")
    void shouldRenderVersionedResourcesWithContextPath() throws Exception {
        String html = mockMvc.perform(get("/register/login").contextPath("/register"))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();

        for (String path : new String[]{"/inter/inter.css", "/designsystemet/components.css",
            "/designsystemet/digdir.css", "/css/styles.css", "/favicon.ico"}) {
            String versionedUrl = resourceUrlProvider.getForLookupPath(path);
            assertThat(versionedUrl).isNotNull().isNotEqualTo(path);
            assertThat(html).contains("href=\"/register" + versionedUrl + "\"");
        }

        String headerScriptUrl = resourceUrlProvider.getForLookupPath("/js/header.js");
        assertThat(headerScriptUrl).isNotNull().isNotEqualTo("/js/header.js");
        assertThat(html).contains("src=\"/register" + headerScriptUrl + "\"");
    }

    @Test
    @DisplayName("Rewrite relative font URLs in a versioned stylesheet")
    void rewritesRelativeFontUrlsInsideVersionedStylesheet() throws Exception {
        String stylesheetUrl = resourceUrlProvider.getForLookupPath("/inter/inter.css");
        String fontUrl = resourceUrlProvider.getForLookupPath("/inter/InterVariable.woff2");

        String css = mockMvc.perform(get(stylesheetUrl))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();

        assertThat(css).contains("url(\"" + fontUrl + "\")");
        assertThat(css).doesNotContain("url(\"InterVariable.woff2\")");
    }

    @Test
    @DisplayName("Reject a resource URL with an incorrect content hash")
    void rejectsIncorrectContentHash() throws Exception {
        mockMvc.perform(get("/css/styles-00000000000000000000000000000000.css"))
            .andExpect(status().isNotFound());
    }
}
