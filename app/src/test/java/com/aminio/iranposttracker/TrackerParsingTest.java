package com.aminio.iranposttracker;

import org.jsoup.Jsoup;
import org.junit.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Off-device behaviour of the scraping helpers: CAPTCHA reading, form replay, magic bytes. */
public class TrackerParsingTest {

    private static byte[] bytes(String value) { return value.getBytes(StandardCharsets.UTF_8); }

    @Test public void readsDigitsFromTheSvgCaptcha() {
        String svg = "<svg xmlns='http://www.w3.org/2000/svg'><defs><text>999</text></defs>"
                + "<text x='4' y='18'>4</text><text x='14' y='18'>7</text><text x='24' y='18'>2</text></svg>";
        assertEquals("472", Tracker.readSvgCode(bytes(svg), "image/svg+xml"));
    }

    @Test public void ignoresHiddenTrapDigitsAndRepeatedRuns() {
        String hidden = "<svg><text display='none'>111</text><text>2</text><text>3</text><text>4</text></svg>";
        assertEquals("234", Tracker.readSvgCode(bytes(hidden), "image/svg+xml"));
        String repeated = "<svg><text>7</text><text>7</text><text>7</text></svg>";
        assertEquals("repeat guard", "", Tracker.readSvgCode(bytes(repeated), "image/svg+xml"));
    }

    @Test public void refusesNonSvgPayloads() {
        assertEquals("", Tracker.readSvgCode(bytes("plain text"), "text/html"));
        assertEquals("", Tracker.readSvgCode(null, "image/svg+xml"));
    }

    @Test public void detectsImagesByMagicBytes() {
        byte[] png = new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14};
        assertTrue(Tracker.isImage(png, "image/png"));
        byte[] jpeg = new byte[]{(byte) 0xff, (byte) 0xd8, (byte) 0xff, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20};
        assertTrue(Tracker.isImage(jpeg, "image/jpeg"));
        assertTrue(Tracker.isImage(bytes("<svg xmlns='x'></svg>"), "image/svg+xml"));
        assertFalse("html error page is not an image", Tracker.isImage(bytes("<html><body>err</body></html>".repeat(3)), "text/html"));
        assertFalse(Tracker.isImage(new byte[]{1, 2}, "image/png"));
    }

    @Test public void collectsAntiforgeryTokenForTheDetailsPost() {
        String html = "<form id='f'><input name='__RequestVerificationToken' type='hidden' value='CfDJ8AbC'/></form>";
        assertEquals("CfDJ8AbC", Tracker.antiforgeryToken(html));
        assertEquals("", Tracker.antiforgeryToken("<html></html>"));
        assertEquals("", Tracker.antiforgeryToken(null));
    }

    @Test public void replaysEverySearchFormFieldExceptTheTwoOwnedOnes() {
        String html = "<form id='searchForm'>"
                + "<input name='ParcelCode' value='stale'/>"
                + "<input name='Captcha' value='stale'/>"
                + "<input name='ReturnUrl' value='/New'/>"
                + "<input name='Disabled' value='x' disabled/>"
                + "<select name='Kind'><option selected value='1'>a</option></select>"
                + "</form>";
        java.util.Map<String, String> fields = Tracker.formFields(Jsoup.parse(html));
        assertFalse(fields.containsKey("ParcelCode"));
        assertFalse(fields.containsKey("Captcha"));
        assertFalse(fields.containsKey("Disabled"));
        assertEquals("/New", fields.get("ReturnUrl"));
        assertEquals("1", fields.get("Kind"));
    }
}
