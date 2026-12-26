package com.aminio.iranposttracker;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Covers the mapping tables the brief §3 asked to preserve, the four-stage projection used by the
 * redesigned stepper, and the delivery detection that drives the "Delivered" filter.
 */
public class StatusMapperTest {

    @Test public void mapsEveryDocumentedPhrase() {
        assertEquals("Package Registered", StatusMapper.getStatus("قبول مرسوله"));
        assertEquals("Entering", StatusMapper.getStatus("ورود مرسوله از دفتر پستی"));
        assertEquals("Preparing", StatusMapper.getStatus("آماده سازی مرسوله جهت ارسال"));
        assertEquals("Dispatched", StatusMapper.getStatus("بارگیری جهت ارسال"));
        assertEquals("Out for Delivery", StatusMapper.getStatus("مرسوله جهت توزیع تحویل نامه رسان شده است"));
        assertEquals("Delivered", StatusMapper.getStatus("مرسوله تحویل گیرنده گردیده است"));
        assertEquals("Arrived at Facility", StatusMapper.getStatus("ورود مرسوله به منطقه پستی"));
        assertEquals("In Transit", StatusMapper.getStatus("مرسوله به منطقه پستی"));
    }

    @Test public void ignoresZeroWidthJoinerAndExtraWhitespace() {
        // زwnj form of آماده‌سازی must still hit the space-separated rule
        assertEquals("Preparing", StatusMapper.getStatus("آماده‌سازی مرسوله جهت ارسال"));
        assertEquals("Preparing", StatusMapper.getStatus("  آماده   سازی مرسوله جهت   ارسال "));
        assertTrue(StatusMapper.normalize("الف‌ب").indexOf('‌') < 0);
    }

    @Test public void ruleOrderDecidesAmbiguity() {
        // "مرسوله تحویل گیرنده گردیده است" contains both the delivered and the courier wording
        assertEquals("Delivered", StatusMapper.getStatus("مرسوله جهت توزیع تحویل نامه رسان شده است و مرسوله تحویل گیرنده گردیده است"));
        // the short "مرسوله به منطقه پستی" rule is checked after the "ورود …" rule
        assertEquals("Arrived at Facility", StatusMapper.getStatus("ورود مرسوله به منطقه پستی"));
    }

    @Test public void unknownTextStaysUnknown() {
        assertEquals("Unknown", StatusMapper.getStatus(""));
        assertEquals("Unknown", StatusMapper.getStatus("ارسال شده به انبار central"));
        assertEquals("Unknown", StatusMapper.getStatus(null));
    }

    @Test public void stagesProjectOntoFourSteps() {
        assertEquals(StatusMapper.STEP_ACCEPT, StatusMapper.stepForStatus("Package Registered"));
        assertEquals(StatusMapper.STEP_PREPARE, StatusMapper.stepForStatus("Preparing"));
        assertEquals(StatusMapper.STEP_PREPARE, StatusMapper.stepForStatus("Entering"));
        assertEquals(StatusMapper.STEP_TRANSIT, StatusMapper.stepForStatus("Dispatched"));
        assertEquals(StatusMapper.STEP_TRANSIT, StatusMapper.stepForStatus("In Transit"));
        assertEquals(StatusMapper.STEP_TRANSIT, StatusMapper.stepForStatus("Arrived at Facility"));
        assertEquals(StatusMapper.STEP_DELIVER, StatusMapper.stepForStatus("Out for Delivery"));
        assertEquals(StatusMapper.STEP_DELIVER, StatusMapper.stepForStatus("Delivered"));
        assertEquals(StatusMapper.STEP_NONE, StatusMapper.stepForStatus("Unknown"));
        assertEquals(StatusMapper.STEP_NONE, StatusMapper.stepForStatus(null));
    }

    @Test public void registeredIsTheOnlyStageNeedingAMobile() {
        assertTrue(StatusMapper.isRegistered("قبول مرسوله"));
        assertFalse(StatusMapper.isRegistered("مرسوله تحویل گیرنده گردیده است"));
        assertFalse(StatusMapper.isRegistered("رهسپار شد"));
    }

    @Test public void deliveredDetectionCoversMarkerAndSynonyms() {
        assertTrue(StatusMapper.isDelivered("✓ Delivered"));
        assertTrue(StatusMapper.isDelivered("مرسوله تحویل گیرنده گردیده است"));
        assertTrue(StatusMapper.isDelivered("مرسوله تحویل شد"));
        assertFalse(StatusMapper.isDelivered("قبول مرسوله"));
        assertFalse(StatusMapper.isDelivered(null));
    }

    @Test public void reachedStepUsesTheNewestEventOfAnOrderedLog() {
        String events = "مرسوله تحویل گیرنده گردیده است | 1405-09-24 11:02 - 11:04 | تهران\n"
                + "بارگیری جهت ارسال | 1405-09-23 09:15 - 09:20 | کرج\n"
                + "قبول مرسوله | 1405-09-17 18:28 - 18:28 |";
        assertEquals(StatusMapper.STEP_DELIVER, StatusMapper.reachedStep(events));
        assertEquals(StatusMapper.STEP_ACCEPT, StatusMapper.reachedStep("قبول مرسوله | 1405-09-17 |"));
        assertEquals(StatusMapper.STEP_NONE, StatusMapper.reachedStep(""));
    }

    @Test public void splitsStoredEventLines() {
        String[] parts = StatusMapper.parts("قبول مرسوله  |  1405-09-17 - 18:28  |  تهران ");
        assertEquals("قبول مرسوله", parts[0]);
        assertEquals("1405-09-17 - 18:28", parts[1]);
        assertEquals("تهران", parts[2]);
        String[] when = StatusMapper.splitWhen(parts[1]);
        assertEquals("1405-09-17", when[0]);
        assertEquals("18:28", when[1]);
        String[] single = StatusMapper.splitWhen("1405-09-17");
        assertEquals("1405-09-17", single[0]);
        assertEquals("", single[1]);
    }

    @Test public void firstLineReadsTheNewestStoredEvent() {
        assertEquals("a | 1", StatusMapper.firstLine("a | 1\nb | 2\n"));
        assertEquals("", StatusMapper.firstLine(null));
        assertEquals("", StatusMapper.firstLine("   "));
    }
}
