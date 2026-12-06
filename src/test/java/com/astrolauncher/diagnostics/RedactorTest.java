package com.astrolauncher.diagnostics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RedactorTest {
    @Test void accessTokenArgument() {
        assertEquals("--accessToken ***", Redactor.redact("--accessToken abc123secret"));
    }
    @Test void keyValueSecrets() {
        String r = Redactor.redact("password=hunter2 and refresh_token: 0.AAAA-bbbb client_secret=zzz");
        assertFalse(r.contains("hunter2") || r.contains("0.AAAA") || r.contains("zzz"), r);
    }
    @Test void bearerAndJwt() {
        String r = Redactor.redact("Authorization: Bearer abcdefghijklmnop1234 eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ4In0.c2lnbmF0dXJl");
        assertFalse(r.contains("abcdefghijklmnop1234"));
        assertFalse(r.contains("eyJhbGci"));
    }
    @Test void personalPaths() {
        assertEquals("C:\\Users\\<user>\\AppData\\x", Redactor.redact("C:\\Users\\Bob\\AppData\\x"));
        assertEquals("/home/<user>/.astrolauncher", Redactor.redact("/home/bob/.astrolauncher"));
    }
    @Test void harmlessTextIsUntouched() {
        assertEquals("Loading world at 12 fps", Redactor.redact("Loading world at 12 fps"));
        assertEquals("", Redactor.redact(null));
    }
}
