package com.astrolauncher.atlas;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

/**
 * Reads Minecraft Java world data directly from disk and renders a top-down surface map:
 * {@code level.dat} for spawn/name, {@code playerdata/*.dat} for player markers, and the
 * 4096-byte-header region files ({@code r.<x>.<z>.mca}) whose 1.18+ chunk NBT sections are
 * decoded (block palette + packed indices) to find the topmost block of every column.
 *
 * Legacy pre-1.18 chunks use a different section layout and render as empty (reported via
 * the missing-chunk count); everything modern (1.18-1.21+) is supported.
 */
public final class WorldAtlas {

    private WorldAtlas() { }

    /** Progress callback invoked on the rendering thread; implementations must be thread-safe. */
    @FunctionalInterface
    public interface Progress {
        void onProgress(int chunksDone, int chunksTotal);
    }

    public record PlayerMarker(String name, double x, double z, String dimension) { }

    public record WorldInfo(String name, int spawnX, int spawnY, int spawnZ, List<PlayerMarker> players) { }

    /** Row-major ARGB pixels, width == height == sizeBlocks. */
    public record RenderResult(int[] pixels, int width, int height,
                               int minBlockX, int minBlockZ, int chunksRendered, int chunksMissing) { }

    // ------------------------------------------------------------------ world metadata

    /** Parses level.dat (spawn, name) and playerdata/*.dat (markers) for one save folder. */
    public static WorldInfo loadWorldInfo(Path worldDir) {
        String folderName = worldDir.getFileName() == null ? "World" : worldDir.getFileName().toString();
        String name = folderName;
        int spawnX = 0;
        int spawnY = 64;
        int spawnZ = 0;

        Map<String, Object> level = readGzippedNbt(worldDir.resolve("level.dat"));
        if (level != null) {
            Map<String, Object> data = asMap(level.get("Data"));
            if (data != null) {
                if (data.get("LevelName") instanceof String s && !s.isBlank()) name = s;
                spawnX = asInt(data.get("SpawnX"), 0);
                spawnY = asInt(data.get("SpawnY"), 64);
                spawnZ = asInt(data.get("SpawnZ"), 0);
            }
        }

        List<PlayerMarker> players = new ArrayList<>();
        Path playerDir = worldDir.resolve("playerdata");
        if (Files.isDirectory(playerDir)) {
            try (var stream = Files.list(playerDir)) {
                for (Path file : stream.filter(p -> p.getFileName().toString().endsWith(".dat")).sorted().toList()) {
                    Map<String, Object> player = readGzippedNbt(file);
                    if (player == null) continue;
                    double x = 0;
                    double z = 0;
                    boolean hasPos = false;
                    if (player.get("Pos") instanceof List<?> pos && pos.size() >= 3) {
                        x = asDouble(pos.get(0), 0);
                        z = asDouble(pos.get(2), 0);
                        hasPos = true;
                    }
                    if (!hasPos) continue;
                    String dimension = player.get("Dimension") instanceof String d ? d : "";
                    String fileName = file.getFileName().toString();
                    String playerName = fileName.substring(0, fileName.length() - ".dat".length());
                    players.add(new PlayerMarker(playerName, x, z, dimension));
                }
            } catch (IOException ignored) {
                // markers are cosmetic
            }
        }
        return new WorldInfo(name, spawnX, spawnY, spawnZ, players);
    }

    private static Map<String, Object> readGzippedNbt(Path file) {
        try {
            if (!Files.isRegularFile(file)) return null;
            byte[] raw;
            try (InputStream in = new GZIPInputStream(Files.newInputStream(file))) {
                raw = in.readAllBytes();
            }
            return NbtReader.parse(raw);
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ rendering

    /** Renders a square surface map (1 pixel per block) centered on the given block coords. */
    public static RenderResult render(Path dimensionDir, int centerX, int centerZ, int sizeBlocks,
                                      Progress progress) throws IOException {
        int minBlockX = centerX - sizeBlocks / 2;
        int minBlockZ = centerZ - sizeBlocks / 2;
        int[] pixels = new int[sizeBlocks * sizeBlocks];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = 0xFF232733; // unloaded / void
        }

        int minChunkX = Math.floorDiv(minBlockX, 16);
        int maxChunkX = Math.floorDiv(minBlockX + sizeBlocks - 1, 16);
        int minChunkZ = Math.floorDiv(minBlockZ, 16);
        int maxChunkZ = Math.floorDiv(minBlockZ + sizeBlocks - 1, 16);
        int total = (maxChunkX - minChunkX + 1) * (maxChunkZ - minChunkZ + 1);

        int rendered = 0;
        int missing = 0;
        int done = 0;
        RegionReader regions = new RegionReader();
        try {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                for (int cx = minChunkX; cx <= maxChunkX; cx++) {
                    Map<String, Object> chunkRoot;
                    try {
                        chunkRoot = regions.chunkRoot(dimensionDir, cx, cz);
                    } catch (IOException e) {
                        chunkRoot = null;
                    }
                    if (chunkRoot == null) {
                        missing++;
                    } else {
                        List<SectionData> sections = parseSections(chunkRoot);
                        if (sections.isEmpty()) {
                            missing++;
                        } else {
                            rendered++;
                            renderChunk(sections, cx, cz, minBlockX, minBlockZ, sizeBlocks, pixels);
                        }
                    }
                    done++;
                    if (progress != null) {
                        progress.onProgress(done, total);
                    }
                }
            }
        } finally {
            regions.close();
        }
        return new RenderResult(pixels, sizeBlocks, sizeBlocks, minBlockX, minBlockZ, rendered, missing);
    }

    private static void renderChunk(List<SectionData> sections, int chunkX, int chunkZ,
                                    int minBlockX, int minBlockZ, int sizeBlocks, int[] pixels) {
        int basePixelX = chunkX * 16 - minBlockX;
        int basePixelZ = chunkZ * 16 - minBlockZ;
        for (int lz = 0; lz < 16; lz++) {
            int pixelZ = basePixelZ + lz;
            if (pixelZ < 0 || pixelZ >= sizeBlocks) continue;
            for (int lx = 0; lx < 16; lx++) {
                int pixelX = basePixelX + lx;
                if (pixelX < 0 || pixelX >= sizeBlocks) continue;
                Surface surface = surfaceAt(sections, lx, lz);
                if (surface != null) {
                    pixels[pixelZ * sizeBlocks + pixelX] = surface.argb();
                }
            }
        }
    }

    private record Surface(String blockName, int y) {
        int argb() {
            return colorFor(blockName, y);
        }
    }

    /** Topmost non-air block of one column, scanning sections from the sky down. */
    private static Surface surfaceAt(List<SectionData> sectionsDesc, int lx, int lz) {
        for (SectionData section : sectionsDesc) {
            for (int ly = 15; ly >= 0; ly--) {
                String name = section.blockAt(lx, ly, lz);
                if (!isAir(name)) {
                    return new Surface(name, section.y * 16 + ly);
                }
            }
        }
        return null;
    }

    private static boolean isAir(String blockName) {
        String local = localName(blockName);
        return local.equals("air") || local.equals("cave_air") || local.equals("void_air");
    }

    private static String localName(String blockName) {
        if (blockName == null) return "";
        int colon = blockName.indexOf(':');
        return colon >= 0 ? blockName.substring(colon + 1) : blockName;
    }

    // ------------------------------------------------------------------ chunk sections

    private static final class SectionData {
        final int y;
        final String[] palette;
        final short[] indices; // 4096 entries, index = (ly << 8) | (lz << 4) | lx

        SectionData(int y, String[] palette, short[] indices) {
            this.y = y;
            this.palette = palette;
            this.indices = indices;
        }

        String blockAt(int lx, int ly, int lz) {
            int idx = indices[(ly << 8) | (lz << 4) | lx];
            if (idx < 0 || idx >= palette.length) return "minecraft:air";
            return palette[idx];
        }
    }

    @SuppressWarnings("unchecked")
    private static List<SectionData> parseSections(Map<String, Object> chunkRoot) {
        List<Object> rawSections = null;
        if (chunkRoot.get("sections") instanceof List<?> list) {
            rawSections = (List<Object>) list;
        }
        if (rawSections == null) {
            return List.of(); // legacy layout or empty chunk
        }
        List<SectionData> out = new ArrayList<>(rawSections.size());
        for (Object raw : rawSections) {
            if (!(raw instanceof Map)) continue;
            Map<String, Object> section = (Map<String, Object>) raw;
            Map<String, Object> blockStates = asMap(section.get("block_states"));
            if (blockStates == null) continue;
            List<String> palette = new ArrayList<>();
            if (blockStates.get("palette") instanceof List<?> paletteList) {
                for (Object entry : paletteList) {
                    Map<String, Object> paletteEntry = asMap(entry);
                    String blockName = paletteEntry != null && paletteEntry.get("Name") instanceof String n
                            ? n : "minecraft:air";
                    palette.add(blockName);
                }
            }
            if (palette.isEmpty()) {
                palette.add("minecraft:air");
            }
            long[] data = blockStates.get("data") instanceof long[] arr ? arr : null;
            int sectionY = asInt(section.get("Y"), 0);
            out.add(new SectionData(sectionY, palette.toArray(new String[0]), decodeIndices(palette.size(), data)));
        }
        out.sort(Comparator.comparingInt((SectionData s) -> s.y).reversed());
        return out;
    }

    /** Padded packed indices: entries never cross a long boundary (the 1.16+ format). */
    private static short[] decodeIndices(int paletteSize, long[] data) {
        short[] indices = new short[4096];
        if (data == null || paletteSize <= 1) {
            return indices; // all palette[0]
        }
        int bits = Math.max(4, 32 - Integer.numberOfLeadingZeros(paletteSize - 1));
        int entriesPerLong = 64 / bits;
        long mask = (1L << bits) - 1;
        for (int i = 0; i < 4096; i++) {
            int word = i / entriesPerLong;
            if (word >= data.length) break;
            int shift = (i % entriesPerLong) * bits;
            indices[i] = (short) ((data[word] >>> shift) & mask);
        }
        return indices;
    }

    // ------------------------------------------------------------------ region files

    private static final class RegionReader implements AutoCloseable {
        private final Map<Path, RegionFile> open = new HashMap<>();

        Map<String, Object> chunkRoot(Path dimensionDir, int chunkX, int chunkZ) throws IOException {
            int regionX = Math.floorDiv(chunkX, 32);
            int regionZ = Math.floorDiv(chunkZ, 32);
            int localX = Math.floorMod(chunkX, 32);
            int localZ = Math.floorMod(chunkZ, 32);
            Path regionPath = dimensionDir.resolve("region")
                    .resolve("r." + regionX + "." + regionZ + ".mca");
            if (!Files.isRegularFile(regionPath)) {
                return null;
            }
            RegionFile region = open.computeIfAbsent(regionPath, path -> {
                try {
                    return new RegionFile(path);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            });
            int index = localZ * 32 + localX;
            int headerEntry = region.headerInt(index);
            int sectorOffset = headerEntry >>> 8;
            if (sectorOffset == 0) {
                return null; // chunk not generated
            }
            region.raf.seek(sectorOffset * 4096L);
            int length = region.raf.readInt();
            if (length <= 0) return null;
            int compression = region.raf.readUnsignedByte();
            byte[] compressed = new byte[length - 1];
            region.raf.readFully(compressed);
            byte[] nbt = decompress(compression, compressed);
            if (nbt == null) return null;
            try {
                return NbtReader.parse(nbt);
            } catch (Exception e) {
                return null; // corrupt chunk data must never kill a whole render
            }
        }


        private static byte[] decompress(int compression, byte[] data) {
            try (InputStream in = switch (compression) {
                case 1 -> new GZIPInputStream(new ByteArrayInputStream(data));
                case 2 -> new InflaterInputStream(new ByteArrayInputStream(data));
                default -> new ByteArrayInputStream(data);
            }) {
                return in.readAllBytes();
            } catch (IOException e) {
                return null;
            }
        }

        @Override
        public void close() {
            for (RegionFile region : open.values()) {
                try {
                    region.raf.close();
                } catch (IOException ignored) { }
            }
            open.clear();
        }

        private static final class RegionFile {
            final RandomAccessFile raf;
            final byte[] header = new byte[4096];

            RegionFile(Path path) throws IOException {
                this.raf = new RandomAccessFile(path.toFile(), "r");
                if (raf.length() < 4096) {
                    throw new EOFException("Region file shorter than its header: " + path);
                }
                raf.readFully(header);
            }

            int headerInt(int chunkIndex) {
                int off = chunkIndex * 4;
                return ((header[off] & 0xFF) << 24) | ((header[off + 1] & 0xFF) << 16)
                        | ((header[off + 2] & 0xFF) << 8) | (header[off + 3] & 0xFF);
            }
        }
    }

    // ------------------------------------------------------------------ block colours

    static int colorFor(String blockName, int y) {
        String n = localName(blockName).toLowerCase(Locale.ROOT);
        int base;
        switch (n) {
            case "grass_block", "short_grass", "tall_grass", "fern", "large_fern" -> base = 0x5FA83C;
            case "dirt", "coarse_dirt", "rooted_dirt", "mud", "podzol", "mycelium", "grass_path",
                    "dirt_path" -> base = 0x8A5A33;
            case "stone", "cobblestone", "mossy_cobblestone", "andesite" -> base = 0x828282;
            case "deepslate", "cobbled_deepslate" -> base = 0x4A4A52;
            case "granite" -> base = 0x9A7B6B;
            case "diorite" -> base = 0xB8B8B8;
            case "sand", "red_sand" -> base = 0xDCD29B;
            case "gravel" -> base = 0x8A837E;
            case "clay" -> base = 0x9CA3B2;
            case "water", "bubble_column" -> base = 0x3F76E4;
            case "lava" -> base = 0xE25822;
            case "bedrock" -> base = 0x2B2B2B;
            case "obsidian" -> base = 0x1E1226;
            case "netherrack" -> base = 0x6E2727;
            case "soul_sand", "soul_soil" -> base = 0x4A3A2E;
            case "nether_wart_block", "warped_wart_block" -> base = 0x7A1F1F;
            case "end_stone" -> base = 0xDFE8A8;
            case "snow_block", "snow" -> base = 0xF2F5F5;
            case "ice", "packed_ice", "blue_ice", "frosted_ice" -> base = 0x9FC8E8;
            case "oak_log", "oak_wood", "spruce_log", "spruce_wood", "birch_log", "birch_wood",
                    "jungle_log", "jungle_wood", "acacia_log", "acacia_wood", "dark_oak_log",
                    "dark_oak_wood", "mangrove_log", "mangrove_wood", "cherry_log", "cherry_wood",
                    "crimson_stem", "warped_stem" -> base = 0x6B5133;
            case "oak_leaves", "dark_oak_leaves" -> base = 0x3E7A26;
            case "spruce_leaves" -> base = 0x2E5E2E;
            case "birch_leaves" -> base = 0x6FA83C;
            case "jungle_leaves" -> base = 0x2E7A3A;
            case "acacia_leaves" -> base = 0x5A8A3C;
            case "mangrove_leaves" -> base = 0x2F6B33;
            case "cherry_leaves" -> base = 0xE8A7C3;
            case "azalea_leaves", "flowering_azalea_leaves" -> base = 0x4A8A4A;
            case "crimson_fungus", "warped_fungus" -> base = 0x9A4A5A;
            case "pumpkin", "carved_pumpkin" -> base = 0xD97E1E;
            case "melon" -> base = 0x8AA63C;
            case "hay_block" -> base = 0xD9B83C;
            case "glowstone" -> base = 0xF5D67A;
            case "sea_lantern" -> base = 0xCFE8DD;
            case "magma_block" -> base = 0x8A3B12;
            case "glass", "tinted_glass" -> base = 0xBFE3EA;
            case "tnt" -> base = 0xC94A24;
            default -> base = fallbackColor(n);
        }
        // Gentle altitude shading so mountains read as mountains.
        double shade = Math.max(0.62, Math.min(1.18, 0.78 + (y + 64) / 384.0 * 0.45));
        int r = Math.min(255, (int) (((base >> 16) & 0xFF) * shade));
        int g = Math.min(255, (int) (((base >> 8) & 0xFF) * shade));
        int b = Math.min(255, (int) ((base & 0xFF) * shade));
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static int fallbackColor(String n) {
        if (n.contains("leaves")) return 0x447A2E;
        if (n.contains("planks") || n.contains("wood") || n.contains("log") || n.contains("stem")
                || n.contains("hyphae")) return 0x8A6B42;
        if (n.contains("ore")) return 0x7A7A7A;
        if (n.contains("terracotta") || n.contains("concrete") || n.contains("wool")) return 0xA85A44;
        if (n.contains("coral")) return 0xE88A7A;
        if (n.contains("ice")) return 0x9FC8E8;
        if (n.contains("sand")) return 0xDCD29B;
        if (n.contains("stone") || n.contains("cobble") || n.contains("brick") || n.contains("deepslate")) {
            return 0x767676;
        }
        if (n.contains("nether")) return 0x6E2727;
        if (n.contains("end_stone")) return 0xDFE8A8;
        // Deterministic hash tint for everything else (flowers, crops, misc blocks...).
        int h = n.hashCode();
        int r = 96 + Math.floorMod(h, 80);
        int g = 96 + Math.floorMod(h >> 8, 80);
        int b = 96 + Math.floorMod(h >> 16, 80);
        return (r << 16) | (g << 8) | b;
    }

    // ------------------------------------------------------------------ small helpers

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return value instanceof Map ? (Map<String, Object>) value : null;
    }

    private static int asInt(Object value, int fallback) {
        return value instanceof Number n ? n.intValue() : fallback;
    }

    private static double asDouble(Object value, double fallback) {
        return value instanceof Number n ? n.doubleValue() : fallback;
    }
}
