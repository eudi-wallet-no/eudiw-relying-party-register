package no.idporten.eudiw.rp.register.lookup.web.resource.intendeduse;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MultiLangStringResource(
    @JsonProperty("lang")
    String lang,

    @JsonProperty("content")
    String content
) { }
