package com.nongda.service;

import com.nongda.common.BizException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * 文件存储服务：把上传的图片落盘，返回可访问的相对路径。
 *
 * 存储结构（相对运行目录）：
 *   uploads/2026/11/05/u1_ab12cd34.jpg
 *            └── 按日期分目录，文件名带用户 id + 随机串，防冲突也防猜测
 *
 * 对外访问走 WebMvcConfig 里的静态映射：/files/** -> file:uploads/
 */
@Service
public class FileStorageService {

    /** 允许的图片后缀（小写） */
    private static final Set<String> ALLOWED_EXT = Set.of("jpg", "jpeg", "png", "gif", "webp", "bmp");

    private final Path rootDir;

    public FileStorageService(@Value("${app.upload-dir:uploads}") String uploadDir) {
        this.rootDir = Paths.get(uploadDir).toAbsolutePath().normalize();
    }

    /**
     * 保存图片，返回相对路径（如 "2026/11/05/u1_ab12.jpg"）。
     * 该路径同时用于：磁盘定位、/files/** 静态访问、query_log.image_path 留痕。
     */
    public String saveImage(MultipartFile file, Long userId) {
        if (file == null || file.isEmpty()) {
            throw new BizException("文件为空");
        }

        String original = file.getOriginalFilename();
        String ext = extOf(original);
        if (!ALLOWED_EXT.contains(ext)) {
            throw new BizException("只支持 " + String.join("/", ALLOWED_EXT) + " 格式的图片");
        }

        String dateDir = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy/MM/dd"));
        String name = "u" + userId + "_" + UUID.randomUUID().toString().substring(0, 8) + "." + ext;
        String relative = dateDir + "/" + name;

        try {
            Path target = rootDir.resolve(relative);
            Files.createDirectories(target.getParent());
            file.transferTo(target);
            return relative.replace('\\', '/');
        } catch (IOException | IllegalStateException e) {
            throw new BizException("图片保存失败：" + e.getMessage());
        }
    }

    /** 磁盘根目录，给 WebMvcConfig 拼静态映射用 */
    public Path getRootDir() {
        return rootDir;
    }

    private static String extOf(String filename) {
        if (filename == null || !filename.contains(".")) {
            return "";
        }
        return filename.substring(filename.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }
}
