package com.wchung.qrshare;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.nio.charset.StandardCharsets;

public class Base64CodecTest {

    @Test
    public void roundTripsAllPaddingLengths() {
        byte[] empty = new byte[0];
        assertEquals("", Base64Codec.encode(empty));
        assertArrayEquals(empty, Base64Codec.decode(""));

        byte[] one = "f".getBytes(StandardCharsets.UTF_8);
        assertEquals("Zg==", Base64Codec.encode(one));
        assertArrayEquals(one, Base64Codec.decode("Zg=="));

        byte[] two = "fo".getBytes(StandardCharsets.UTF_8);
        assertEquals("Zm8=", Base64Codec.encode(two));
        assertArrayEquals(two, Base64Codec.decode("Zm8="));

        byte[] three = "foo".getBytes(StandardCharsets.UTF_8);
        assertEquals("Zm9v", Base64Codec.encode(three));
        assertArrayEquals(three, Base64Codec.decode("Zm9v"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsNull() {
        Base64Codec.decode(null);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsWrongLength() {
        Base64Codec.decode("abc");
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsMiddlePadding() {
        Base64Codec.decode("AA=A");
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsPaddingBeforeFinalQuantum() {
        Base64Codec.decode("Zg==Zm9v");
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsTriplePadding() {
        Base64Codec.decode("A===");
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsInvalidCharacter() {
        Base64Codec.decode("Zm9*");
    }
}
