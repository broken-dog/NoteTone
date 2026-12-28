package io.github.broken_dog.notetone.instrument;

import io.github.broken_dog.notetone.instrument.OggVorbisInspector.Result;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OggVorbisInspectorTest {

    // libvorbis 编码的 22050 Hz 单声道静音文件的首个标识页，保留编码器写入的 CRC。
    private static final String MONO_PAGE =
            "4f6767530002000000000000000028d2af0800000000d6bf8a65011e"
            + "01766f72626973000000000122560000000000001e9d000000000000a901";

    static byte[] page(int channels) {
        byte[] page = HexFormat.of().parseHex(MONO_PAGE);
        page[39] = (byte) channels;
        return withChecksum(page);
    }

    private static byte[] withChecksum(byte[] page) {
        ByteBuffer.wrap(page).order(ByteOrder.LITTLE_ENDIAN).putInt(22, OggVorbisInspector.checksum(page));
        return page;
    }

    @Test
    void acceptsEncoderHeaderAndClassifiesChannels() {
        assertEquals(Result.MONO, OggVorbisInspector.inspectHeader(HexFormat.of().parseHex(MONO_PAGE)));
        assertEquals(Result.STEREO, OggVorbisInspector.inspectHeader(page(2)));
        assertEquals(Result.UNSUPPORTED_CHANNELS, OggVorbisInspector.inspectHeader(page(6)));
        assertEquals(Result.INVALID_HEADER, OggVorbisInspector.inspectHeader(page(0)));
    }

    @Test
    void rejectsTruncatedAndCorruptPages() {
        byte[] page = page(1);
        for (int length = 0; length < page.length; length++) {
            assertEquals(Result.INVALID_HEADER, OggVorbisInspector.inspectHeader(Arrays.copyOf(page, length)));
        }
        page[14] ^= 1; // 修改流序列号，只有 CRC 检查能发现这一处损坏。
        assertEquals(Result.INVALID_HEADER, OggVorbisInspector.inspectHeader(page));
    }

    @Test
    void rejectsInvalidFieldsEvenWithCorrectChecksum() {
        // Ogg 签名、版本、页标志、段表，Vorbis 包类型、签名、版本、块大小和结束位。
        for (int offset : new int[]{0, 4, 5, 26, 27, 28, 29, 35, 56, 57}) {
            byte[] page = page(1);
            page[offset] = (byte) (offset == 56 ? 0x69 : page[offset] ^ 1);
            assertEquals(Result.INVALID_HEADER, OggVorbisInspector.inspectHeader(withChecksum(page)),
                    "offset " + offset);
        }
        byte[] zeroRate = page(1);
        Arrays.fill(zeroRate, 40, 44, (byte) 0);
        assertEquals(Result.INVALID_HEADER, OggVorbisInspector.inspectHeader(withChecksum(zeroRate)));
    }
}
