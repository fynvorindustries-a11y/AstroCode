package com.astrolauncher.modpack;

import com.astrolauncher.loaders.ModLoader;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ModpackSupportTest {

    @Test
    void mrpackFabricDependencies() {
        var info = ModpackSupport.parseInfo(JsonParser.parseString(
                "{\"dependencies\":{\"minecraft\":\"1.20.1\",\"fabric-loader\":\"0.15.11\"}}").getAsJsonObject());
        assertEquals("1.20.1", info.mcVersion());
        assertEquals(ModLoader.FABRIC, info.loader());
        assertEquals("0.15.11", info.loaderVersion());
    }

    @Test
    void mrpackVanilla() {
        var info = ModpackSupport.parseInfo(JsonParser.parseString(
                "{\"dependencies\":{\"minecraft\":\"1.21\"}}").getAsJsonObject());
        assertNull(info.loader());
    }

    @Test
    void curseForgeForgeLoader() {
        var info = ModpackSupport.parseInfo(JsonParser.parseString(
                "{\"minecraft\":{\"version\":\"1.20.1\",\"modLoaders\":[{\"id\":\"forge-47.2.0\",\"primary\":true}]}}").getAsJsonObject());
        assertEquals(ModLoader.FORGE, info.loader());
        assertEquals("47.2.0", info.loaderVersion());
    }

    @Test
    void packPathsCannotEscapeTheGameFolder() {
        Path root = Path.of("/tmp/instance");
        assertNotNull(ModpackSupport.safeResolve(root, "mods/a.jar"));
        assertNull(ModpackSupport.safeResolve(root, "../evil.jar"));
        assertNull(ModpackSupport.safeResolve(root, "mods/../../evil.jar"));
    }
}
