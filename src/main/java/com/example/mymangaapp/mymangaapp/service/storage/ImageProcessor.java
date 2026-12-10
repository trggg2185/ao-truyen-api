package com.example.mymangaapp.mymangaapp.service.storage;

import com.example.mymangaapp.mymangaapp.exception.AppException;
import com.example.mymangaapp.mymangaapp.exception.ResponseCode;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import net.coobird.thumbnailator.Thumbnails;
import net.coobird.thumbnailator.geometry.Positions;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.Set;

// Class này chỉ chuyên xử lý ảnh
@Component
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class ImageProcessor {

    public static String OUTPUT_EXTENSION = "webp";
    public static String OUTPUT_CONTENT_TYPE = "image/webp";

    static Set<String> VALID_EXTENSIONS = Set.of("jpg", "jpeg", "png", "webp");
    static float QUALITY = 0.8f; // chất lượng ảnh
    static long MAX_PIXELS = 40_000_000L; // ~160MB ARGB tối đa khi giải nén, chống bom ảnh
    static int AVATAR_SIZE = 256; // kích thước chiều dài + rộng của avatar (áp dụng cả user và group)
    static int PAGE_MAX_WIDTH = 1200; // kích thước chiều rộng tối đa của ảnh cho chương truyện
    static int GROUP_COVER_WIDTH = 1200; // kích thước chiều rộng ảnh bìa nhóm dịch, ngang 3:1
    static int GROUP_COVER_HEIGHT = 400; // kích thước chiều cao ảnh bìa nhóm dịch

    /** Ảnh trang truyện: luôn giải nén kiểm tra kích thước, giới hạn chiều rộng 1200px, mã hoá lại sang webp. */
    public byte[] optimize(MultipartFile file) throws IOException {
        validate(file);
        BufferedImage source = readImage(file);
        return fitWidth(source, PAGE_MAX_WIDTH);
    }

    /** Avatar vuông 256x256, dùng cho cả user và nhóm dịch. */
    public byte[] toAvatar(MultipartFile file) throws IOException {
        validate(file);
        return cropToRatio(readImage(file), AVATAR_SIZE, AVATAR_SIZE);
    }

    /** Bìa nhóm dịch (ngang): cắt giữa theo tỷ lệ 3:1, tối đa 1200x400. */
    public byte[] toGroupCover(MultipartFile file) throws IOException {
        validate(file);
        return cropToRatio(readImage(file), GROUP_COVER_WIDTH, GROUP_COVER_HEIGHT);
    }

    // ----------------------------- dùng chung ----------------------------- //

    // Giới hạn chiều rộng, giữ tỷ lệ; ảnh nhỏ hơn thì giữ nguyên, không phóng to
    private byte[] fitWidth(BufferedImage source, int maxWidth) throws IOException {
        Thumbnails.Builder<BufferedImage> builder = Thumbnails.of(source);
        // Ảnh nhỏ hơn max width thì giữ nguyên kích thước, không phóng to
        builder = source.getWidth() > maxWidth ? builder.width(maxWidth) : builder.scale(1.0);
        return encode(builder);
    }

    // Cắt ở giữa theo đúng tỷ lệ targetW:targetH rồi thu nhỏ về tối đa targetW x targetH
    private byte[] cropToRatio(BufferedImage source, int targetW, int targetH) throws IOException {
        double ratio = (double) targetW / targetH;

        // Vùng cắt lớn nhất có đúng tỷ lệ đích
        int regionW = source.getWidth();
        int regionH = (int) Math.round(regionW / ratio);
        if (regionH > source.getHeight()) {
            regionH = source.getHeight();
            regionW = (int) Math.round(regionH * ratio);
        }

        // Ảnh nhỏ hơn kích thước đích thì giữ nguyên, không phóng to
        double scale = Math.min(1.0, (double) regionW / targetW);
        int outW = (int) Math.round(targetW * scale);
        int outH = (int) Math.round(targetH * scale);

        return encode(Thumbnails.of(source)
                .sourceRegion(Positions.CENTER, regionW, regionH)
                .size(outW, outH));
    }

    private byte[] encode(Thumbnails.Builder<BufferedImage> builder) throws IOException {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        builder.outputQuality(QUALITY).outputFormat(OUTPUT_EXTENSION).toOutputStream(os);
        return os.toByteArray();
    }

    private String validate(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new AppException(ResponseCode.FILE_REQUIRED);
        }
        String extension = StringUtils.getFilenameExtension(file.getOriginalFilename());
        if (extension == null || !VALID_EXTENSIONS.contains(extension.toLowerCase())) {
            throw new AppException(ResponseCode.FILE_INVALID);
        }
        return extension.toLowerCase();
    }

    // Đọc kích thước TRƯỚC khi giải nén toàn bộ ảnh, đồng thời xác nhận đây đúng là file ảnh
    private BufferedImage readImage(MultipartFile file) throws IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(file.getInputStream())) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) throw new AppException(ResponseCode.FILE_INVALID);

            ImageReader reader = readers.next();
            try {
                reader.setInput(in);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0) {
                    throw new AppException(ResponseCode.FILE_INVALID);
                }
                long pixels = (long) width * height;
                if (pixels > MAX_PIXELS) {
                    throw new AppException(ResponseCode.FILE_SIZE_INVALID);
                }
                BufferedImage image = reader.read(0);
                if (image == null) {
                    throw new AppException(ResponseCode.FILE_INVALID);
                }
                return image;
            } catch (IOException | IllegalArgumentException ex) {
                throw new AppException(ResponseCode.FILE_INVALID);
            } finally {
                reader.dispose();
            }
        }
    }
}
