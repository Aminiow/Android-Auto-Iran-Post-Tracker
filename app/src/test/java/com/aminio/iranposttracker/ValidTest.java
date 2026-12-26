package com.aminio.iranposttracker;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Rules from the brief §2 (mobile) and the postal site (tracking number lengths). */
public class ValidTest {

    @Test public void normalisesPersianAndArabicDigits() {
        assertEquals("09123456789", Valid.digits("۰۹۱۲۳۴۵۶۷۸۹"));
        assertEquals("12345", Valid.digits(" ١٢٣٤٥ "));
        assertEquals("", Valid.digits("abc"));
        assertEquals("", Valid.digits(null));
    }

    @Test public void trackingCodeAcceptsOnlySiteLengths() {
        assertTrue(Valid.isTrackingCode("594860501900148640003111"));   // 24 digits
        assertTrue(Valid.isTrackingCode("1234567890123"));              // 13
        assertTrue(Valid.isTrackingCode("12345678901234"));             // 14
        assertFalse("12 digits", Valid.isTrackingCode("123456789012"));
        assertFalse("15 digits", Valid.isTrackingCode("123456789012345"));
        assertFalse("23 digits", Valid.isTrackingCode("59486050190014864000311"));
    }

    @Test public void mobileMustBeElevenDigitsStartingWith09() {
        assertTrue(Valid.isMobile("09123456789"));
        assertTrue("persian input is normalised", Valid.isMobile("۰۹۱۲۳۴۵۶۷۸۹"));
        assertTrue("spaces / dashes tolerated", Valid.isMobile("0912 345-6789"));
        assertFalse("too short", Valid.isMobile("0912345678"));
        assertFalse("too long", Valid.isMobile("091234567890"));
        assertFalse("wrong prefix", Valid.isMobile("08123456789"));
        assertFalse("country code", Valid.isMobile("989123456789"));
        assertFalse("empty", Valid.isMobile(""));
    }

    @Test public void partialInputStaysValidWhileTyping() {
        assertTrue(Valid.looksLikeMobile(""));
        assertTrue(Valid.looksLikeMobile("09"));
        assertTrue(Valid.looksLikeCode("1234567890123"));
        assertFalse(Valid.looksLikeMobile("0812"));
    }

    @Test public void formatsAndMasksForDisplayOnly() {
        assertEquals("0912 345 6789", Valid.formatMobile("09123456789"));
        assertEquals("0912•••6789", Valid.maskMobile("09123456789"));
        assertEquals("123", Valid.formatMobile("123"));
    }

    @Test public void passcodeNeedsFourCharacters() {
        assertTrue(Valid.isPasscode("1234"));
        assertTrue(Valid.isPasscode("  abcd "));
        assertFalse(Valid.isPasscode("123"));
        assertFalse(Valid.isPasscode(null));
    }
}
