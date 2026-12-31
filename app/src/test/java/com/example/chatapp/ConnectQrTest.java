package com.example.chatapp;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class ConnectQrTest {
    @Test public void accountIdRoundTrips() {
        assertEquals("alice_123", ConnectQr.accountId(ConnectQr.payload("alice_123")));
    }

    @Test public void rejectsOtherCodes() {
        assertNull(ConnectQr.accountId(null));
        assertNull(ConnectQr.accountId("https://example.com/alice"));
        assertNull(ConnectQr.accountId("chatapp://connect/alice?other=1"));
        assertNull(ConnectQr.accountId("chatapp://connect/"));
    }
}
