package com.astrolauncher.discord;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;

import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Discord IPC over a Windows named pipe ({@code \\.\pipe\discord-ipc-N}), using
 * JNA to call kernel32 directly — no bundled native helper needed.
 */
final class WindowsPipeTransport implements DiscordIpcTransport {

    private static final int GENERIC_READ = 0x80000000;
    private static final int GENERIC_WRITE = 0x40000000;
    private static final int OPEN_EXISTING = 3;
    private static final int FILE_ATTRIBUTE_NORMAL = 0x80;
    private static final int ERROR_FILE_NOT_FOUND = 2;
    private static final int ERROR_PIPE_BUSY = 231;
    private static final Pointer INVALID_HANDLE = new Pointer(-1);

    private interface Kernel32 extends Library {
        Kernel32 INSTANCE = Native.load("kernel32", Kernel32.class);

        Pointer CreateFileA(String fileName, int desiredAccess, int shareMode, Pointer securityAttributes,
                            int creationDisposition, int flagsAndAttributes, Pointer templateFile);

        boolean WriteFile(Pointer hFile, byte[] bytes, int nBytesToWrite,
                          IntByReference lpNumberOfBytesWritten, Pointer overlapped);

        boolean ReadFile(Pointer hFile, byte[] buffer, int nBytesToRead,
                         IntByReference lpNumberOfBytesRead, Pointer overlapped);

        boolean CloseHandle(Pointer hObject);
    }

    private final Pointer handle;

    private WindowsPipeTransport(Pointer handle) {
        this.handle = handle;
    }

    /** Tries discord-ipc-0 … 9, waiting briefly when a pipe is busy. */
    static WindowsPipeTransport connect() throws IOException {
        Kernel32 kernel32;
        try {
            kernel32 = Kernel32.INSTANCE;
        } catch (Throwable t) {
            throw new IOException("Windows pipe API unavailable (JNA failed to load): " + t.getMessage(), t);
        }
        int lastError = 0;
        for (int i = 0; i < 10; i++) {
            String name = "\\\\.\\pipe\\discord-ipc-" + i;
            for (int attempt = 0; attempt < 20; attempt++) {
                Pointer handle = kernel32.CreateFileA(name, GENERIC_READ | GENERIC_WRITE, 0, null,
                        OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, null);
                if (handle != null && !INVALID_HANDLE.equals(handle)) {
                    return new WindowsPipeTransport(handle);
                }
                lastError = Native.getLastError();
                if (lastError != ERROR_PIPE_BUSY) {
                    break;
                }
                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted while connecting to Discord", e);
                }
            }
            if (lastError != ERROR_FILE_NOT_FOUND && lastError != ERROR_PIPE_BUSY) {
                // Other errors (access denied etc.) — still try the next pipe number.
            }
        }
        throw new IOException("Discord IPC pipe not found (Discord is not running?) lastError=" + lastError);
    }

    @Override
    public synchronized void writeFrame(int opcode, byte[] payload) throws IOException {
        writeExact(DiscordIpcTransport.frameBytes(opcode, payload));
    }

    @Override
    public Frame readFrame() throws IOException {
        byte[] header = new byte[8];
        int headerBytes = readUpTo(header, 0, 8);
        if (headerBytes == 0) {
            return null; // clean EOF: Discord closed the pipe
        }
        if (headerBytes < 8) {
            throw new EOFException("Truncated Discord IPC header");
        }
        int[] parsed = DiscordIpcTransport.parseHeader(header);
        byte[] payload = new byte[parsed[1]];
        readExact(payload);
        return new Frame(parsed[0], new String(payload, StandardCharsets.UTF_8));
    }

    @Override
    public synchronized void close() {
        try {
            Kernel32.INSTANCE.CloseHandle(handle);
        } catch (Throwable ignored) {
            // Already closed/broken — nothing to clean up.
        }
    }

    /** Writes every byte, in chunks (JNA byte arrays always start at offset 0). */
    private void writeExact(byte[] data) throws IOException {
        byte[] chunk = new byte[4096];
        int offset = 0;
        while (offset < data.length) {
            int n = Math.min(chunk.length, data.length - offset);
            System.arraycopy(data, offset, chunk, 0, n);
            IntByReference written = new IntByReference();
            if (!Kernel32.INSTANCE.WriteFile(handle, chunk, n, written, null)) {
                throw new IOException("WriteFile to Discord pipe failed, error=" + Native.getLastError());
            }
            int wrote = written.getValue();
            if (wrote <= 0) {
                throw new IOException("WriteFile to Discord pipe wrote 0 bytes");
            }
            offset += wrote;
        }
    }

    private void readExact(byte[] data) throws IOException {
        int got = readUpTo(data, 0, data.length);
        if (got < data.length) {
            throw new EOFException("Truncated Discord IPC frame");
        }
    }

    /** Reads up to {@code length} bytes into {@code data} at {@code offset}; returns how many arrived. */
    private int readUpTo(byte[] data, int offset, int length) throws IOException {
        byte[] chunk = new byte[4096];
        int filled = 0;
        while (filled < length) {
            int n = Math.min(chunk.length, length - filled);
            IntByReference read = new IntByReference();
            if (!Kernel32.INSTANCE.ReadFile(handle, chunk, n, read, null)) {
                if (filled == 0) {
                    return 0; // broken pipe / closed: treat as EOF
                }
                throw new IOException("ReadFile from Discord pipe failed, error=" + Native.getLastError());
            }
            int got = read.getValue();
            if (got <= 0) {
                break;
            }
            System.arraycopy(chunk, 0, data, offset + filled, got);
            filled += got;
        }
        return filled;
    }
}
