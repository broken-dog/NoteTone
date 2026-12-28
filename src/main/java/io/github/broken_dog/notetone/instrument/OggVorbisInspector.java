package io.github.broken_dog.notetone.instrument;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** 仅检查独立 Ogg Vorbis 文件的首个逻辑页，不解码后续音频。 */
final class OggVorbisInspector {

    enum Result { MONO, STEREO, UNSUPPORTED_CHANNELS, INVALID_HEADER, UNREADABLE }

    // Vorbis I：首个 Ogg 页由 27 字节页头、1 字节段表和 30 字节标识包组成。
    private static final int PAGE_SIZE = 27 + 1 + 30;
    private static final int CRC_OFFSET = 22;
    private static final byte[] OGG = "OggS".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] VORBIS = "vorbis".getBytes(StandardCharsets.US_ASCII);

    private OggVorbisInspector() {
    }

    static Result inspect(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            return inspectHeader(in.readNBytes(PAGE_SIZE));
        } catch (IOException | SecurityException e) {
            return Result.UNREADABLE;
        }
    }

    static Result inspectHeader(byte[] page) {
        if (page.length != PAGE_SIZE || !Arrays.equals(page, 0, 4, OGG, 0, OGG.length)) {
            return Result.INVALID_HEADER;
        }
        ByteBuffer header = ByteBuffer.wrap(page).order(ByteOrder.LITTLE_ENDIAN);
        // Ogg 版本 0、流起始页、粒度位置与页序号为 0、单段标识包。
        if (page[4] != 0 || page[5] != 2 || header.getLong(6) != 0 || header.getInt(18) != 0
                || page[26] != 1 || page[27] != 30 || header.getInt(CRC_OFFSET) != checksum(page)) {
            return Result.INVALID_HEADER;
        }
        // Vorbis 标识包类型 1、版本 0，采样率是无符号 32 位整数。
        if (page[28] != 1 || !Arrays.equals(page, 29, 35, VORBIS, 0, VORBIS.length)
                || header.getInt(35) != 0 || header.getInt(40) == 0) {
            return Result.INVALID_HEADER;
        }
        int smallBlock = page[56] & 0x0f;
        int largeBlock = Byte.toUnsignedInt(page[56]) >>> 4;
        if (smallBlock < 6 || smallBlock > largeBlock || largeBlock > 13 || (page[57] & 1) == 0) {
            return Result.INVALID_HEADER;
        }
        return switch (Byte.toUnsignedInt(page[39])) {
            case 0 -> Result.INVALID_HEADER;
            case 1 -> Result.MONO;
            case 2 -> Result.STEREO;
            default -> Result.UNSUPPORTED_CHANNELS;
        };
    }

    // RFC 3533 §6.1：Ogg CRC 按高位优先计算，校验字段自身视为零。
    static int checksum(byte[] page) {
        int crc = 0;
        for (int i = 0; i < page.length; i++) {
            if (i < CRC_OFFSET || i >= CRC_OFFSET + 4) {
                crc ^= page[i] << 24;
            }
            for (int bit = 0; bit < 8; bit++) {
                crc = (crc << 1) ^ (crc < 0 ? 0x04c11db7 : 0);
            }
        }
        return crc;
    }
}
