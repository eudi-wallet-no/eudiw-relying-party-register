package no.idporten.eudiw.rp.register.lookup.testdata;

import static org.junit.jupiter.api.Assertions.assertTrue;

public final class RenderedPageRegions {

    private RenderedPageRegions() {
    }

    public static String between(String page, String startMarker, String endTag) {
        int start = page.indexOf(startMarker);
        assertTrue(start >= 0, "Missing region: " + startMarker);

        int end = page.indexOf(endTag, start);
        assertTrue(end >= 0, "Missing closing tag: " + endTag);

        return page.substring(start, end + endTag.length());
    }
}
