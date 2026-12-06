package com.astrolauncher.diagnostics;

import java.util.regex.Pattern;

/**
 * Scrubs secrets and personal paths from text before it is shown, copied or exported.
 * Game output contains the launch command line, which includes the access token.
 */
public final class Redactor {

    private Redactor() {}

    private static final Pattern ACCESS_TOKEN_ARG = Pattern.compile("(?i)(--accessToken\\s+)\\S+");
    private static final Pattern KEY_VALUE_SECRET = Pattern.compile("(?i)\\b(access[_-]?token|refresh[_-]?token|client[_-]?secret|password|session(?:id)?)\\b(\\s*[=:]\\s*)[^\\s,;\"']+");
    private static final Pattern JWT = Pattern.compile("eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}");
    private static final Pattern BEARER = Pattern.compile("(?i)(bearer\\s+)[A-Za-z0-9._~+/=-]{12,}");
    private static final Pattern SESSION_TOKEN = Pattern.compile("(?i)(token:)[A-Za-z0-9._-]{12,}");

    public static String redact(String text) {
        if (text == null || text.isEmpty()) return text == null ? "" : text;
        String t = text;
        t = ACCESS_TOKEN_ARG.matcher(t).replaceAll("$1***");
        t = JWT.matcher(t).replaceAll("***");
        t = BEARER.matcher(t).replaceAll("$1***");
        t = SESSION_TOKEN.matcher(t).replaceAll("$1***");
        t = KEY_VALUE_SECRET.matcher(t).replaceAll("$1$2***");
        t = hidePersonalPaths(t);
        return t;
    }

    /** C:\Users\Alice\... and /home/alice/... -> the folder name is replaced, the rest of the path stays useful. */
    static String hidePersonalPaths(String t) {
        t = t.replaceAll("(?i)([A-Za-z]:[\\\\/]+Users[\\\\/]+)[^\\\\/\\s\"']+", "$1<user>");
        t = t.replaceAll("(/home/)[^/\\s\"']+", "$1<user>");
        t = t.replaceAll("(/Users/)[^/\\s\"']+", "$1<user>");
        return t;
    }
}
