package com.wchung.qrshare;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PayloadsTest {

    @Test
    public void wifiEscapesDelimiters() {
        assertEquals("WIFI:T:WPA;S:My\\;Net;P:pa\\:ss;H:true;;",
                Payloads.wifi("My;Net", "pa:ss", "WPA", true));
    }

    @Test
    public void wifiOmitsAnEmptyPassword() {
        assertEquals("WIFI:T:nopass;S:Guest;;", Payloads.wifi("Guest", "", "nopass", false));
        assertEquals("WIFI:T:WPA;S:Office;P:secret;;",
                Payloads.wifi("Office", "secret", "wpa", false));
    }

    @Test
    public void vcardHasTheRequiredProperties() {
        String card = Payloads.vcard("Asha Rao", "+919876543210", "asha@example.com", "Acme");
        assertTrue(card.startsWith("BEGIN:VCARD\r\nVERSION:3.0\r\n"));
        assertTrue(card.contains("FN:Asha Rao"));
        assertTrue(card.contains("TEL;TYPE=CELL:+919876543210"));
        assertTrue(card.contains("EMAIL;TYPE=INTERNET:asha@example.com"));
        assertTrue(card.endsWith("END:VCARD"));
    }

    @Test
    public void upiUsesInrAndSkipsEmptyFields() {
        assertEquals("upi://pay?pa=asha%40okhdfcbank&pn=Asha&cu=INR",
                Payloads.upi("asha@okhdfcbank", "Asha", "", ""));
        assertEquals("upi://pay?pa=a%40b&am=250&cu=INR&tn=Chai",
                Payloads.upi("a@b", "", "250", "Chai"));
    }

    @Test
    public void eventConvertsDatesToIcsFormat() {
        String event = Payloads.event("Standup", "Room 1", "2026-01-31 09:30", "2026-01-31 09:45");
        assertTrue(event.contains("DTSTART:20260131T093000"));
        assertTrue(event.contains("DTEND:20260131T094500"));
        assertTrue(event.contains("LOCATION:Room 1"));
    }

    @Test
    public void telStripsSpaces() {
        assertEquals("tel:+919876543210", Payloads.tel("+91 98765 43210"));
    }

    @Test
    public void totpCarriesTheStandardParameters() {
        String totp = Payloads.totp("JBSWY3DPEHPK3PXP", "Acme", "asha@acme.com");
        assertTrue(totp.startsWith("otpauth://totp/Acme%3Aasha%40acme.com?secret=JBSWY3DPEHPK3PXP"));
        assertTrue(totp.contains("algorithm=SHA1"));
        assertTrue(totp.contains("digits=6"));
        assertTrue(totp.contains("period=30"));
    }

    @Test
    public void readsBackTheWifiFieldsItWrote() {
        String payload = Payloads.wifi("My;Net", "pa:ss", "WPA", false);
        assertEquals("My;Net", Payloads.wifiSsid(payload));
        assertEquals("pa:ss", Payloads.wifiPassword(payload));
    }

    @Test
    public void readsBackVcardFields() {
        String card = Payloads.vcard("Asha Rao", "+919876543210", "asha@example.com", "Acme");
        assertEquals("Asha Rao", Payloads.vcardField(card, "FN"));
        assertEquals("+919876543210", Payloads.vcardField(card, "TEL"));
        assertEquals("asha@example.com", Payloads.vcardField(card, "EMAIL"));
    }

    @Test
    public void schemeOfRecognisesFilePayloads() {
        assertEquals("file", Payloads.schemeOf("QRZ1|image/png|gz|AAAA"));
        assertEquals("2fa", Payloads.schemeOf("otpauth://totp/x?secret=Y"));
    }

    @Test
    public void schemeOfClassifiesCommonPayloads() {
        assertEquals("wifi", Payloads.schemeOf(Payloads.wifi("a", "b", "WPA", false)));
        assertEquals("upi", Payloads.schemeOf(Payloads.upi("a@b", "", "", "")));
        assertEquals("link", Payloads.schemeOf("https://example.com"));
        assertEquals("text", Payloads.schemeOf("hello"));
    }

    @Test
    public void schemeOfIsCaseInsensitive() {
        assertEquals("link", Payloads.schemeOf("HTTPS://EXAMPLE.COM"));
        assertEquals("phone", Payloads.schemeOf("TEL:+919876543210"));
        assertEquals("email", Payloads.schemeOf("MAILTO:a@b.com"));
        assertEquals("wifi", Payloads.schemeOf("wifi:T:WPA;S:Home;P:pw;;"));
        assertEquals("contact", Payloads.schemeOf("begin:vcard\r\nend:vcard"));
        assertEquals("event", Payloads.schemeOf("begin:vevent\r\nend:vevent"));
        assertEquals("2fa", Payloads.schemeOf("OTPAUTH://totp/x?secret=JBSWY3DPEHPK3PXP"));
    }

    @Test
    public void vcardUnescapesInSinglePassAndReadsOrgCaseInsensitively() {
        String card = Payloads.vcard("A\\nB;C,D", "+1", "a@b.com", "Acme Corp");
        assertEquals("A\\nB;C,D", Payloads.vcardField(card, "fn"));
        assertEquals("Acme Corp", Payloads.vcardField(card, "ORG"));
        assertEquals("line1\nline2", Payloads.unescapeVcard("line1\\nline2"));
        assertEquals("\\n", Payloads.unescapeVcard("\\\\n"));
    }

    @Test
    public void eventDateRejectsGarbageAndParsesUtc() {
        assertEquals("", Payloads.icsDate("not-a-date"));
        assertTrue(Payloads.eventDateMillis("20260131T093000Z") > 0L);
        assertTrue(Payloads.eventDateMillis("2026-01-31 09:30") > 0L);
        assertEquals(-1L, Payloads.eventDateMillis("2026-99-99 99:99"));
        assertTrue(Payloads.isValidEventDateInput(""));
        assertTrue(Payloads.isValidEventDateInput("2026-01-31 09:30"));
    }

    @Test
    public void validatesCoordinatesAmountsAndBase32() {
        assertTrue(Payloads.isValidCoordinate("12.9716", -90, 90));
        assertTrue(!Payloads.isValidCoordinate("95", -90, 90));
        assertTrue(!Payloads.isValidCoordinate("abc", -180, 180));
        assertTrue(Payloads.isValidAmount(""));
        assertTrue(Payloads.isValidAmount("125.50"));
        assertTrue(!Payloads.isValidAmount("-5"));
        assertTrue(Payloads.isValidBase32("JBSW Y3DP EHPK 3PXP"));
        assertTrue(!Payloads.isValidBase32("1234567890"));
    }
}
