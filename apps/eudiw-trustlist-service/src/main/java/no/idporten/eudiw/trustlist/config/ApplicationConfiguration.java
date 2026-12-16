package no.idporten.eudiw.trustlist.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.filter.ShallowEtagHeaderFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Creating additional application beans.
 * Trustlists are served with validators (ETag, Last-Modified) and a short Cache-Control max-age, so that
 * clients regularly revalidate and pick up a new list published before its "Next update" time.
 * See ETSI TS 119 612 V2.4.1 clause 6.1 (HTTP cache-control of at most 4 hours) and
 * ETSI TS 119 602 V1.1.1 clause 6.3.15 / TS 119 612 clause 5.3.15.
 */
@Configuration
public class ApplicationConfiguration {

    /** ETSI TS 119 612 V2.4.1 clause 6.1: publishers should use cache-control of at most 4 hours. */
    static final Duration MAX_ALLOWED_MAX_AGE = Duration.ofHours(4);

    /**
     * URL patterns of all published trustlists: 612 (.xtsl, .sha2) and 602 (.jws and the JSON view).
     * The plain 612 path (human convenience) is deliberately not included.
     */
    static List<String> trustlistUrlPatterns(Trustlist602Properties props602) {
        List<String> patterns = new ArrayList<>(List.of("*.xtsl", "*.sha2", "*.jws"));
        props602.tsl602().values().forEach(tl -> patterns.add(tl.path()));
        return patterns;
    }

    @Bean
    public FilterRegistrationBean<ShallowEtagHeaderFilter> shallowEtagHeaderFilter(Trustlist602Properties props602) {
        FilterRegistrationBean<ShallowEtagHeaderFilter> filterRegistrationBean
                = new FilterRegistrationBean<>(new ShallowEtagHeaderFilter());
        filterRegistrationBean.setUrlPatterns(trustlistUrlPatterns(props602));
        filterRegistrationBean.setName("etagFilter");
        // Outermost: buffers the response, so the cache control filter can inspect the status before it is sent.
        filterRegistrationBean.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return filterRegistrationBean;
    }

    @Bean
    public FilterRegistrationBean<OncePerRequestFilter> cacheControlFilter(
            Trustlist602Properties props602,
            @Value("${trustlist-service.cache-max-age:PT4H}") Duration maxAge) {
        if (maxAge.isNegative() || maxAge.compareTo(MAX_ALLOWED_MAX_AGE) > 0) {
            throw new IllegalStateException("trustlist-service.cache-max-age must be between 0 and 4 hours (ETSI TS 119 612, 6.1), was " + maxAge);
        }
        String headerValue = CacheControl.maxAge(maxAge).mustRevalidate().getHeaderValue();
        FilterRegistrationBean<OncePerRequestFilter> registration = new FilterRegistrationBean<>(new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request,
                                            HttpServletResponse response,
                                            FilterChain filterChain)
                    throws ServletException, IOException {
                filterChain.doFilter(request, response);
                // Only successful responses and 304 are cacheable by us. Error responses (which may be
                // temporary) must not get an explicit freshness lifetime, or caches could keep them for hours.
                int status = response.getStatus();
                boolean cacheable = (status >= 200 && status < 300) || status == HttpServletResponse.SC_NOT_MODIFIED;
                if (cacheable && !response.isCommitted()
                        && (HttpMethod.GET.matches(request.getMethod()) || HttpMethod.HEAD.matches(request.getMethod()))) {
                    response.setHeader(HttpHeaders.CACHE_CONTROL, headerValue);
                    // The same URL can return different media types depending on Accept (e.g. 602 .jws:
                    // application/jose+json or application/vnd.lote+json), so caches must key on it.
                    response.addHeader(HttpHeaders.VARY, HttpHeaders.ACCEPT);
                }
            }
        });
        registration.setUrlPatterns(trustlistUrlPatterns(props602));
        registration.setName("cacheControlFilter");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
        return registration;
    }

}
