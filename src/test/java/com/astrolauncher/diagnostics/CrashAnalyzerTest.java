package com.astrolauncher.diagnostics;

import com.astrolauncher.diagnostics.CrashAnalyzer.Confidence;
import com.astrolauncher.diagnostics.CrashAnalyzer.Finding;
import com.astrolauncher.diagnostics.CrashAnalyzer.Input;
import com.astrolauncher.diagnostics.CrashAnalyzer.Report;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CrashAnalyzerTest {

    private static Input in(int exit, String crash, String log, String... out) {
        return new Input(exit, "1.21.1", "fabric", 17, 21, 4096, 16384, List.of(out), crash, log, List.of());
    }

    private static Finding find(Report r, String id) {
        return r.findings().stream().filter(f -> f.id().equals(id)).findFirst().orElse(null);
    }

    @Test void wrongJavaIsExplainedWithBothVersions() {
        Report r = CrashAnalyzer.analyze(in(1, "", "",
                "Exception in thread \"main\" java.lang.UnsupportedClassVersionError: net/minecraft/client/main/Main has been compiled by a more recent version of the Java Runtime (class file version 65.0), this version of the Java Runtime only recognizes class file versions up to 61.0"));
        Finding f = find(r, "java-too-old");
        assertNotNull(f);
        assertEquals(Confidence.LIKELY, f.confidence());
        assertTrue(f.explanation().contains("Java 21"), f.explanation());
        assertTrue(f.explanation().contains("Java 17"), f.explanation());
        assertFalse(f.evidence().isEmpty());
    }

    @Test void outOfMemoryMentionsTheLimitAndSuggestsMore() {
        Report r = CrashAnalyzer.analyze(new Input(1, "1.20.1", "forge", 17, 17, 2048, 16384,
                List.of("java.lang.OutOfMemoryError: Java heap space"), "", "", List.of()));
        Finding f = find(r, "memory-oom");
        assertNotNull(f);
        assertTrue(f.explanation().contains("2048"));
        assertTrue(String.join(" ", f.actions()).toLowerCase().contains("raise"));
    }

    @Test void invalidHeapIsNotReportedAsOutOfMemory() {
        Report r = CrashAnalyzer.analyze(in(1, "", "", "Error occurred during initialization of VM", "Invalid maximum heap size: -Xmx99999M"));
        assertNotNull(find(r, "memory-invalid"));
        assertNull(find(r, "memory-oom"));
    }

    @Test void fabricMissingDependencyNamesTheMod() {
        String log = "net.fabricmc.loader.impl.FormattedException: Some of your mods are incompatible with the game or each other!\n"
                + "Incompatible mods found!\n"
                + "A potential solution has been determined:\n"
                + "\t - Install fabric-api, any version.\n"
                + "Mod 'Sodium Extra' (sodium-extra) 0.5.4 requires version 0.5.0 or later of mod 'Sodium' (sodium), which is missing!\n";
        Report r = CrashAnalyzer.analyze(in(1, "", log));
        Finding f = find(r, "missing-dependency");
        assertNotNull(f);
        assertTrue(f.suspectedMods().contains("Sodium Extra"), f.suspectedMods().toString());
    }

    @Test void mixinFailureUsesTheCrashReportsSuspectedMods() {
        String crash = "---- Minecraft Crash Report ----\nDescription: Initializing game\n\n"
                + "org.spongepowered.asm.mixin.transformer.throwables.MixinTransformerError: An unexpected critical error was encountered\n"
                + "Suspected Mods: Lithium (lithium), Iris Shaders (iris)\n";
        Report r = CrashAnalyzer.analyze(in(1, crash, ""));
        Finding f = find(r, "mixin");
        assertNotNull(f);
        assertEquals(Confidence.POSSIBLE, f.confidence(), "a mixin error alone does not prove which mod is at fault");
        assertTrue(f.suspectedMods().stream().anyMatch(s -> s.startsWith("Lithium")));
        assertEquals("Initializing game", r.crashDescription());
    }

    @Test void graphicsDriverProblem() {
        Report r = CrashAnalyzer.analyze(in(1, "", "", "[GLFW error 65543]: WGL: The driver does not appear to support OpenGL"));
        assertNotNull(find(r, "graphics"));
    }

    @Test void windowsNativeCrashCodeIsOnlyPossible() {
        Report r = CrashAnalyzer.analyze(in(-1073741819, "", ""));
        Finding f = find(r, "native-crash");
        assertNotNull(f);
        assertEquals(Confidence.POSSIBLE, f.confidence());
    }

    @Test void unknownFailureAdmitsItDoesNotKnow() {
        Report r = CrashAnalyzer.analyze(in(1, "", "", "something odd happened"));
        assertEquals(1, r.findings().size());
        assertEquals("unknown", r.findings().get(0).id());
        assertEquals(Confidence.POSSIBLE, r.findings().get(0).confidence());
        assertTrue(r.toText().contains("not recognised") || r.toText().contains("was not recognised"));
    }

    @Test void cleanExitProducesNoFindings() {
        assertTrue(CrashAnalyzer.analyze(in(0, "", "", "Stopping!")).findings().isEmpty());
    }

    @Test void secretsNeverAppearInTheReport() {
        String jwt = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJhYmNkZWYifQ.c2lnbmF0dXJlMTIzNDU2";
        Report r = CrashAnalyzer.analyze(in(1, "", "",
                "java.exe -Xmx4G net.minecraft.client.main.Main --username Steve --accessToken " + jwt + " --version 1.21.1",
                "java.lang.OutOfMemoryError: Java heap space at C:\\Users\\RealPerson\\AppData\\Roaming\\.astrolauncher\\x"));
        String text = r.toText();
        assertFalse(text.contains(jwt), "access token leaked");
        assertFalse(text.contains("RealPerson"), "user name leaked");
        assertTrue(text.contains("***"));
    }

    @Test void reportNeverClaimsCertainty() {
        Report r = CrashAnalyzer.analyze(in(1, "", "", "java.lang.OutOfMemoryError: Java heap space"));
        String t = r.toText().toLowerCase();
        assertFalse(t.contains("definitely") || t.contains("certainly") || t.contains("100%"));
    }
}
