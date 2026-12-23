package com.nongda.util;

import com.nongda.common.BizException;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Iterator;

/**
 * 图片合法性校验：只信解码结果，不信浏览器传来的 Content-Type。
 *
 * 为什么不直接 ImageIO.read 读全图？
 *   攻击者可以造一张 "2 万 x 2 万像素" 的图：文件不大，但解码要占几 GB 内存。
 *   所以先用 ImageReader 只读宽高（不解码像素），超限直接拒绝，再读全图做二次确认。
 */
public final class ImageValidator {

    /** 允许的最大边长：超过的话 base64 塞给模型会把请求体顶爆 */
    public static final int MAX_SIDE = 4096;

    private ImageValidator() {
    }

    /**
     * 校验是真实图片、且宽高不超过 4096。
     * 不合法直接抛 BizException，全局异常处理器转成用户能看懂的提示。
     */
    public static void check(MultipartFile file) {
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new BizException("读取上传文件失败");
        }

        // 第一步：只读尺寸（不解码像素，省内存）
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                throw new BizException("这不是一张有效的图片文件");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width > MAX_SIDE || height > MAX_SIDE) {
                    throw new BizException(
                            "图片尺寸过大（" + width + "x" + height + "），请控制在 " + MAX_SIDE + "x" + MAX_SIDE + " 以内");
                }
            } finally {
                reader.dispose();
            }
        } catch (BizException e) {
            throw e;
        } catch (IOException e) {
            throw new BizException("图片解析失败，请换一张试试");
        }

        // 第二步：读一次全图，确认像素数据没损坏（文件头对、内容烂的图也拦住）
        try {
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
            if (img == null) {
                throw new BizException("这不是一张有效的图片文件");
            }
        } catch (BizException e) {
            throw e;
        } catch (IOException e) {
            throw new BizException("图片解析失败，请换一张试试");
        }
    }
}
