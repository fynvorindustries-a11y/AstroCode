package com.astrolauncher.discord;

import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * One Discord local RPC connection (named pipe on Windows, Unix socket elsewhere).
 *
 * <p>Wire format is Discord's IPC framing: an 8-byte little-endian header
 * (opcode, payload length) followed by a UTF-8 JSON payload. Opcode 0 is the
 * handshake, opcode 1 is a frame (READY, SET_ACTIVITY, responses).
 */
public interface DiscordIpcTransport extends Closeable {

    /** A decoded IPC frame. */
    record Frame(int opcode, String payload) {
    }

    /** Connects to the first available Discord IPC endpoint (discord-ipc-0 … 9). */
    static DiscordIpcTransport connect() throws IOException {
        String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
        if (os.contains("win")) {
            return WindowsPipeTransport.connect();
        }
        if (os.contains("mac") || os.contains("linux") || os.contains("nix") || os.contains("nux")) {
            return UnixSocketTransport.connect();
        }
        throw new IOException("Discord Rich Presence is not supported on this operating system (" + os + ")");
    }

    /** Writes one framed message. Implementations must be safe to call from one thread at a time. */
    void writeFrame(int opcode, byte[] payload) throws IOException;

    /** Reads the next frame, or returns {@code null} when the connection is closed (EOF). */
    Frame readFrame() throws IOException;

    @Override
    void close();

    /** Builds header + payload bytes for one frame. */
    static byte[] frameBytes(int opcode, byte[] payload) {
        ByteBuffer buf = ByteBuffer.allocate(8 + payload.length).order(ByteOrder.LITTLE_ENDIAN);
        buf.putInt(opcode);
        buf.putInt(payload.length);
        buf.put(payload);
        return buf.array();
    }

    /** Parses an 8-byte frame header; returns [opcode, length]. */
    static int[] parseHeader(byte[] header) throws IOException {
        if (header.length < 8) {
            throw new IOException("Short Discord IPC header");
        }
        ByteBuffer buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        int opcode = buf.getInt();
        int length = buf.getInt();
        if (length < 0 || length > 1_000_000) {
            throw new IOException("Implausible Discord IPC frame length: " + length);
        }
        return new int[] {opcode, length};
    }
}
