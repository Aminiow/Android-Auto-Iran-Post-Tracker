package com.aminio.iranposttracker;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The receipt reader has to survive markup it has never seen (the brief ships a failure sample only),
 * so the parser is schema-free. These tests pin the harvested shapes down.
 */
public class ReceiptTest {

    /** Bootstrappy post.ir style fragment: table rows, d-flex pairs, badges and a cost list. */
    private static final String RECEIPT = ""
            + "<div class='insight-sheet'>"
            + "  <p class='insight-accept'>قبول سه‌شنبه 17 آذر ماه 1405، ساعت 18:28</p>"
            + "  <div class='receipt-route'>"
            + "     <div><span>فرستنده</span><strong>شرکت آریا</strong></div>"
            + "     <div><span>گیرنده</span><strong>علی محمدی</strong></div>"
            + "  </div>"
            + "  <table class='table'>"
            + "     <tr><td>شماره مرسوله</td><td>891900526300033060003117</td></tr>"
            + "     <tr><td>تاریخ ثبت</td><td>1405-09-17</td></tr>"
            + "     <tr><td>وزن</td><td>1.2 کیلوگرم</td></tr>"
            + "  </table>"
            + "  <ul class='receipt-costs'>"
            + "     <li><span>اجرت پست</span><span>12,400 ریال</span></li>"
            + "     <li><span>بیمه</span><span>2,000 ریال</span></li>"
            + "     <li class='is-total'><span>قابل پرداخت</span><span>14,400 ریال</span></li>"
            + "  </ul>"
            + "  <div class='receipt-chips'><span>پیشتاز</span><span>ساعتی</span></div>"
            + "</div>";

    @Test public void readsLabelValueRows() {
        Receipt receipt = Receipt.parse(RECEIPT);
        assertFalse(receipt.isEmpty());
        assertTrue(receipt.fields.toString().contains("وزن"));
        assertTrue(receipt.fields.toString().contains("1.2"));
        assertEquals("شرکت آریا", receipt.sender);
        assertEquals("علی محمدی", receipt.receiver);
        assertTrue(receipt.acceptLine.startsWith("قبول"));
    }

    @Test public void readsCostRowsAndTotal() {
        Receipt receipt = Receipt.parse(RECEIPT);
        assertFalse(receipt.costs.isEmpty());
        assertTrue(receipt.total.contains("14,400"));
        assertTrue(receipt.asText().contains("قابل پرداخت"));
    }

    @Test public void readsChips() {
        Receipt receipt = Receipt.parse(RECEIPT);
        assertTrue(receipt.chips.contains("پیشتاز"));
    }

    @Test public void colonLinesAreUnderstoodWithoutTables() {
        Receipt receipt = Receipt.parse("<div><p>کد رهگیری : 594860526200410100003111</p>"
                + "<p>وضعیت : قبول مرسوله</p></div>");
        assertFalse("harvested something", receipt.fields.isEmpty());
        assertTrue(receipt.asText().contains("594860526200410100003111"));
    }

    @Test public void failureFragmentYieldsNothing() {
        Receipt receipt = Receipt.parse("<div class='notice notice--danger'>"
                + "<i class='fas fa-circle-xmark'></i><span>جزئیاتی پیدا نشد.</span></div>");
        assertTrue(receipt.isEmpty());
        assertTrue(receipt.plainText.contains("جزئیاتی پیدا نشد"));
    }

    @Test public void emptyAndGarbageInputNeverThrow() {
        assertTrue(Receipt.parse(null).isEmpty());
        assertTrue(Receipt.parse("").isEmpty());
        assertTrue(Receipt.parse("   ").isEmpty());
        assertTrue(Receipt.parse("<div").isEmpty() || Receipt.parse("<div").plainText.isEmpty());
    }

    @Test public void encodeDecodeRoundTripKeepsEveryBucket() {
        Receipt source = Receipt.parse(RECEIPT);
        Receipt restored = Receipt.decode(source.encode());
        assertEquals(source.sender, restored.sender);
        assertEquals(source.receiver, restored.receiver);
        assertEquals(source.acceptLine, restored.acceptLine);
        assertEquals(source.total, restored.total);
        assertEquals(source.fields.size(), restored.fields.size());
        assertEquals(source.costs.size(), restored.costs.size());
        assertEquals(source.chips.size(), restored.chips.size());
        assertEquals(source.fields.get(0).label, restored.fields.get(0).label);
        assertEquals(source.fields.get(0).value, restored.fields.get(0).value);
    }

    @Test public void asTextFallsBackToPlainTextFields() {
        Receipt receipt = new Receipt();
        receipt.plainText = "رسید مرسوله 12345";
        assertEquals("رسید مرسوله 12345", receipt.asText());
    }
}
