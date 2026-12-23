package com.nongda.util;

import com.nongda.common.BizException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * ImageValidator 测试：合法图片放行，伪造图片与超大尺寸拦下。
 * 用 ImageIO 现场生成图片，不依赖任何外部资源文件。
 */
class ImageValidatorTest {

    @Test
    void acceptRealImage() throws IOException {
        MockMultipartFile file = png(20, 20);
        assertDoesNotThrow(() -> ImageValidator.check(file));
    }

    @Test
    void rejectNonImageBytes() {
        MockMultipartFile fake = new MockMultipartFile("file", "fake.png", "image/png", "not an image".getBytes());
        assertThrows(BizException.class, () -> ImageValidator.check(fake));
    }

    @Test
    void rejectOversizeImage() throws IOException {
        // 宽 5000 超过 MAX_SIDE(4096)，应在只读尺寸阶段就被拒
        MockMultipartFile big = png(ImageValidator.MAX_SIDE + 1, 10);
        assertThrows(BizException.class, () -> ImageValidator.check(big));
    }

    /** 生成一张指定宽高的 PNG，包成 MultipartFile */
    private static MockMultipartFile png(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return new MockMultipartFile("file", "leaf.png", "image/png", out.toByteArray());
    }
}
