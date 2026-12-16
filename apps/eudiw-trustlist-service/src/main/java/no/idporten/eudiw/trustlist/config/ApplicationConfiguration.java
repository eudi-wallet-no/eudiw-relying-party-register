package no.idporten.eudiw.trustlist.config;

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

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Creating additional application beans.
 * <p>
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
            protected void doFilterInternal(jakarta.servlet.http.HttpServletRequest request,
                                            jakarta.servlet.http.HttpServletResponse response,
                                            jakarta.servlet.FilterChain filterChain)
                    throws jakarta.servlet.ServletException, java.io.IOException {
                if (HttpMethod.GET.matches(request.getMethod()) || HttpMethod.HEAD.matches(request.getMethod())) {
                    response.setHeader(HttpHeaders.CACHE_CONTROL, headerValue);
                }
                filterChain.doFilter(request, response);
            }
        });
        registration.setUrlPatterns(trustlistUrlPatterns(props602));
        registration.setName("cacheControlFilter");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

}
