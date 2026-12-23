package com.nongda.util;

import org.springframework.util.MimeType;
import org.springframework.util.MimeTypeUtils;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/**
 * 图片 MIME 类型工具。
 *
 * 为什么不能直接信 file.getContentType()：
 *   这个值是上传方自己填的，可能为空、可能是 application/octet-stream。
 *   Spring AI 只把 mimeType 以 image/ 开头的 Media 当图片发给模型，
 *   前缀不对图片会被当成别的类型，模型就 "看不见" 图了。
 */
public final class MimeUtil {

    /** 视觉模型支持的格式：JPEG / PNG / GIF / WebP */
    private static final Map<String, String> EXT_TO_MIME = Map.of(
            "jpg", "image/jpeg",
            "jpeg", "image/jpeg",
            "png", "image/png",
            "gif", "image/gif",
            "webp", "image/webp");

    private MimeUtil() {
    }

    /**
     * 三层兜底：
     *   1. Content-Type 是 image/ 开头  → 直接用（绝大多数情况）
     *   2. 否则按文件名后缀判断
     *   3. 都没有  → 按 jpeg（模型按内容判断格式，标签错也不影响识别）
     */
    public static MimeType resolveImageMime(MultipartFile file) {
        String contentType = file.getContentType();
        if (contentType != null && contentType.startsWith("image/")) {
            return MimeType.valueOf(contentType);
        }
        String name = file.getOriginalFilename();
        if (name != null) {
            int dot = name.lastIndexOf('.');
            if (dot >= 0) {
                String mime = EXT_TO_MIME.get(name.substring(dot + 1).toLowerCase());
                if (mime != null) {
                    return MimeType.valueOf(mime);
                }
            }
        }
        return MimeTypeUtils.IMAGE_JPEG;
    }
}
