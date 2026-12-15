package com.astrolauncher.diagnostics;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** Finds the crash report and log that belong to the launch that just failed (not older ones). */
public final class CrashReportLocator {

    private CrashReportLocator() {}

    public record Found(String crashReport, Path crashReportFile, String latestLog) {}

    private static final int MAX_CRASH_CHARS = 200_000;
    private static final int LOG_TAIL_LINES = 600;
    /** Clock slack: a crash file counts if it was written at or after (launch start - this). */
    private static final long SLACK_MS = 5_000;

    /**
     * @param launchStartMillis when this launch began; anything written before it is from an earlier session
     */
    public static Found find(Path gameDir, long launchStartMillis) {
        Path crashFile = null;
        String crash = "";
        String log = "";
        if (gameDir != null) {
            crashFile = newestCrashReport(gameDir.resolve("crash-reports"), launchStartMillis - SLACK_MS);
            if (crashFile != null) crash = readTail(crashFile, MAX_CRASH_CHARS);
            Path latest = gameDir.resolve("logs").resolve("latest.log");
            try {
                if (Files.isRegularFile(latest) && Files.getLastModifiedTime(latest).toMillis() >= launchStartMillis - SLACK_MS) {
                    log = lastLines(latest, LOG_TAIL_LINES);
                }
            } catch (IOException ignored) { }
        }
        return new Found(crash, crashFile, log);
    }

    private static Path newestCrashReport(Path dir, long notBeforeMillis) {
        if (!Files.isDirectory(dir)) return null;
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(p -> {
                        String n = p.getFileName().toString();
                        return n.startsWith("crash-") && n.endsWith(".txt");
                    })
                    .filter(p -> modified(p) >= notBeforeMillis)
                    .max((a, b) -> Long.compare(modified(a), modified(b)))
                    .orElse(null);
        } catch (IOException e) {
            return null;
        }
    }

    private static long modified(Path p) {
        try { return Files.getLastModifiedTime(p).toMillis(); } catch (IOException e) { return 0; }
    }

    private static String readTail(Path file, int maxChars) {
        try {
            String s = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            return s.length() > maxChars ? s.substring(0, maxChars) : s; // the useful part of a crash report is at the top
        } catch (IOException e) {
            return "";
        }
    }

    private static String lastLines(Path file, int n) {
        try {
            List<String> all = Files.readAllLines(file, StandardCharsets.UTF_8);
            return String.join("\n", all.subList(Math.max(0, all.size() - n), all.size()));
        } catch (IOException | RuntimeException e) {
            // Invalid UTF-8 in a log is not worth failing over: fall back to a lossy read.
            try {
                String s = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
                List<String> lines = new ArrayList<>(List.of(s.split("\\R")));
                return String.join("\n", lines.subList(Math.max(0, lines.size() - n), lines.size()));
            } catch (IOException ex) {
                return "";
            }
        }
    }
}
