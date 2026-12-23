package com.nongda.util;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * MimeUtil 三层兜底规则测试：Content-Type 优先，其次文件名后缀，最后 jpeg。
 */
class MimeUtilTest {

    @Test
    void useContentTypeWhenItIsImage() {
        MockMultipartFile file = new MockMultipartFile("file", "a.bin", "image/png", new byte[]{1});
        assertEquals("image/png", MimeUtil.resolveImageMime(file).toString());
    }

    @Test
    void fallbackToExtensionWhenContentTypeIsOctetStream() {
        MockMultipartFile file = new MockMultipartFile("file", "leaf.WEBP", "application/octet-stream", new byte[]{1});
        assertEquals("image/webp", MimeUtil.resolveImageMime(file).toString());
    }

    @Test
    void fallbackToJpegWhenNothingUsable() {
        MockMultipartFile noName = new MockMultipartFile("file", null, null, new byte[]{1});
        assertEquals("image/jpeg", MimeUtil.resolveImageMime(noName).toString());

        MockMultipartFile unknownExt = new MockMultipartFile("file", "a.txt", null, new byte[]{1});
        assertEquals("image/jpeg", MimeUtil.resolveImageMime(unknownExt).toString());
    }
}
