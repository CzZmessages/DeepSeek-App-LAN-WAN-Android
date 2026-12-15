package com.czz.dsh_app.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BHostProfileTest {

    private static BHostProfile profile(String name, String host, String token,
                                        String cookie, String sessionId) {
        return new BHostProfile("id", name, host, token, cookie, sessionId, "标题", 0, 1L);
    }

    @Test
    public void displayNameFallsBackToHost() {
        assertEquals("http://h/", profile("", "http://h/", "t", "", "").displayName());
        assertEquals("我的主机", profile("我的主机", "http://h/", "t", "", "").displayName());
    }

    @Test
    public void hasCredentialsWhenTokenOrCookieSet() {
        assertTrue(profile("", "h", "t", "", "").hasCredentials());
        assertTrue(profile("", "h", "", "c", "").hasCredentials());
        assertFalse(profile("", "h", "", "", "").hasCredentials());
    }

    @Test
    public void hasSessionOnlyWhenIdPresent() {
        assertTrue(profile("", "h", "t", "", "s").hasSession());
        assertFalse(profile("", "h", "t", "", "").hasSession());
    }

    @Test
    public void nullFieldsBecomeEmpty() {
        BHostProfile p = new BHostProfile(null, null, null, null, null, null, null, 0, 0);
        assertEquals("", p.getId());
        assertEquals("", p.getName());
        assertEquals("", p.getHost());
        assertFalse(p.hasCredentials());
        assertFalse(p.hasSession());
        assertEquals("", p.displayName());
    }
}
