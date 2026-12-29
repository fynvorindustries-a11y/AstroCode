package com.astrolauncher.discord;

import java.io.EOFException;
import java.io.IOException;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Discord IPC over a Unix domain socket ({@code $XDG_RUNTIME_DIR/discord-ipc-N},
 * falling back to {@code $TMPDIR} and {@code /tmp}). Used on macOS/Linux.
 */
final class UnixSocketTransport implements DiscordIpcTransport {

    private final SocketChannel channel;

    private UnixSocketTransport(SocketChannel channel) {
        this.channel = channel;
    }

    static UnixSocketTransport connect() throws IOException {
        List<Path> dirs = new ArrayList<>();
        String xdg = System.getenv("XDG_RUNTIME_DIR");
        if (xdg != null && !xdg.isBlank()) {
            dirs.add(Path.of(xdg));
        }
        String tmp = System.getenv("TMPDIR");
        if (tmp != null && !tmp.isBlank()) {
            dirs.add(Path.of(tmp));
        }
        dirs.add(Path.of("/tmp"));

        IOException last = null;
        for (Path dir : dirs) {
            for (int i = 0; i < 10; i++) {
                Path socket = dir.resolve("discord-ipc-" + i);
                if (!Files.exists(socket)) {
                    continue;
                }
                try {
                    SocketChannel channel = SocketChannel.open();
                    channel.configureBlocking(true);
                    channel.connect(UnixDomainSocketAddress.of(socket));
                    return new UnixSocketTransport(channel);
                } catch (IOException e) {
                    last = e;
                }
            }
        }
        throw new IOException("Discord IPC socket not found (Discord is not running?)", last);
    }

    @Override
    public synchronized void writeFrame(int opcode, byte[] payload) throws IOException {
        ByteBuffer buf = ByteBuffer.wrap(DiscordIpcTransport.frameBytes(opcode, payload));
        while (buf.hasRemaining()) {
            channel.write(buf);
        }
    }

    @Override
    public Frame readFrame() throws IOException {
        ByteBuffer header = ByteBuffer.allocate(8);
        int headerBytes = readUpTo(header);
        if (headerBytes == 0) {
            return null;
        }
        if (headerBytes < 8) {
            throw new EOFException("Truncated Discord IPC header");
        }
        int[] parsed = DiscordIpcTransport.parseHeader(header.array());
        ByteBuffer payload = ByteBuffer.allocate(parsed[1]);
        readFully(payload);
        return new Frame(parsed[0], new String(payload.array(), StandardCharsets.UTF_8));
    }

    @Override
    public synchronized void close() {
        try {
            channel.close();
        } catch (IOException ignored) {
            // Already closed.
        }
    }

    private int readUpTo(ByteBuffer buf) throws IOException {
        int total = 0;
        while (buf.hasRemaining()) {
            int read = channel.read(buf);
            if (read < 0) {
                break;
            }
            total += read;
        }
        return total;
    }

    private void readFully(ByteBuffer buf) throws IOException {
        while (buf.hasRemaining()) {
            if (channel.read(buf) < 0) {
                throw new EOFException("Truncated Discord IPC frame");
            }
        }
    }
}
