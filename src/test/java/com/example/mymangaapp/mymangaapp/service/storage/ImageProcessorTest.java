package com.example.mymangaapp.mymangaapp.service.storage;

import com.example.mymangaapp.mymangaapp.exception.AppException;
import com.example.mymangaapp.mymangaapp.exception.ResponseCode;
import com.example.mymangaapp.mymangaapp.utils.StorageKeysUtils;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;

import static org.assertj.core.api.Assertions.*;

class ImageProcessorTest {

    private final ImageProcessor processor = new ImageProcessor();

    @Test
    void rejectsFakeWebpMagicBytesWithoutValidImagePayload() {
        byte[] fakeWebp = "RIFF\u0024\u0000\u0000\u0000WEBPVP8 <script>alert(1)</script>"
                .getBytes(StandardCharsets.ISO_8859_1);
        var file = new MockMultipartFile("file", "payload.webp", "image/webp", fakeWebp);

        assertThatThrownBy(() -> processor.optimize(file))
                .isInstanceOfSatisfying(AppException.class, ex ->
                        assertThat(ex.getResponseCode()).isEqualTo(ResponseCode.FILE_INVALID));
    }

    @Test
    void rejectsPngDecompressionBombBeforeAllocatingPixels() {
        // Header PNG hợp lệ khai báo 20.000 x 20.000 = 400 triệu pixel (> MAX_PIXELS = 40M)
        byte[] ihdrData = ByteBuffer.allocate(13)
                .putInt(20_000).putInt(20_000)
                .put((byte) 8).put((byte) 2).put((byte) 0).put((byte) 0).put((byte) 0)
                .array();
        CRC32 crc = new CRC32();
        crc.update("IHDR".getBytes(StandardCharsets.US_ASCII));
        crc.update(ihdrData);
        ByteBuffer png = ByteBuffer.allocate(8 + 4 + 4 + 13 + 4);
        png.put(new byte[]{(byte) 137, 80, 78, 71, 13, 10, 26, 10});
        png.putInt(13);
        png.put("IHDR".getBytes(StandardCharsets.US_ASCII));
        png.put(ihdrData);
        png.putInt((int) crc.getValue());

        var file = new MockMultipartFile("file", "bomb.png", "image/png", png.array());

        assertThatThrownBy(() -> processor.optimize(file))
                .isInstanceOfSatisfying(AppException.class, ex ->
                        assertThat(ex.getResponseCode()).isEqualTo(ResponseCode.FILE_SIZE_INVALID));
    }

    @Test
    void reencodesValidPngAndWebpCleanly() throws Exception {
        BufferedImage img = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);

        byte[] webpOut = processor.optimize(
                new MockMultipartFile("file", "ok.png", "image/png", baos.toByteArray()));
        assertThat(webpOut.length).isGreaterThan(12);
        assertThat(new String(webpOut, 0, 4, StandardCharsets.US_ASCII)).isEqualTo("RIFF");
        assertThat(new String(webpOut, 8, 4, StandardCharsets.US_ASCII)).isEqualTo("WEBP");

        // Ảnh WebP hợp lệ <= 1MB vẫn phải đi qua decode + re-encode thành công
        byte[] reencoded = processor.optimize(
                new MockMultipartFile("file", "ok.webp", "image/webp", webpOut));
        assertThat(reencoded.length).isGreaterThan(12);
    }

    @Test
    void rejectsTraversalAndMalformedTmpKeys() {
        assertThat(StorageKeysUtils.isTmp("tmp/2026-12-08/123e4567-e89b-12d3-a456-426614174000.webp")).isTrue();
        assertThat(StorageKeysUtils.isTmp("tmp/../users/u1/avatars/x.webp")).isFalse();
        assertThat(StorageKeysUtils.isTmp("tmp/2026-12-08/not-a-uuid.webp")).isFalse();
        assertThat(StorageKeysUtils.isTmp("tmp/2026-12-08/123e4567-e89b-12d3-a456-426614174000.png")).isFalse();
        assertThat(StorageKeysUtils.isTmp(null)).isFalse();
    }
}
