package com.itwangkai.service;

import com.itwangkai.utils.IdUtils;
import lombok.extern.slf4j.Slf4j;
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

/**
 * 本地图片存储，OSS 未配置时的兜底实现。
 *
 * <p>为什么需要它：{@code OssService} 在没配凭据时直接抛「请先配置 OSS_ACCESS_KEY_ID…」，
 * 于是「新增商品」「改头像」这两条主流程在没有云存储的机器上完全走不通 ——
 * 演示时等于功能缺失，而不是「配置没配」。
 *
 * <p>文件落在 {@code app.upload.local-dir}（默认 {@code ./data/uploads}），
 * 按 {@code yyyy/MM} 分目录，由 {@code WebConfig} 用 {@code /uploads/**} 映射出去。
 * 返回的地址带 {@code /api} 前缀，与前端其它请求一致（nginx 会把 {@code /api} 去掉再转发）。
 *
 * <p>⚠️ 文件名完全由服务端生成，<b>不拼接 {@code originalFilename}</b>：
 * 上传文件名里可以是 {@code ../../application.properties}，拼路径就是目录穿越。
 */
@Slf4j
@Service
public class LocalFileStorageService {

    /** 允许的图片扩展名。写死白名单，避免传个 .html / .svg 进来变成存储型 XSS。 */
    private static final Set<String> ALLOWED_EXTENSIONS =
            Set.of("jpg", "jpeg", "png", "gif", "webp", "bmp");

    private static final DateTimeFormatter DATE_PATH =
            DateTimeFormatter.ofPattern("yyyy/MM");

    @Value("${app.upload.local-dir:./data/uploads}")
    private String localDir;

    @Value("${app.upload.public-prefix:/api/uploads}")
    private String publicPrefix;

    /** 上传根目录的绝对路径，供资源映射复用。 */
    public Path root() {
        return Paths.get(localDir).toAbsolutePath().normalize();
    }

    /** 扩展名是否在白名单内。 */
    public static boolean supports(String extension) {
        return extension != null
                && ALLOWED_EXTENSIONS.contains(extension.toLowerCase(Locale.ROOT));
    }

    /**
     * 保存图片，返回可直接给前端用的访问地址。
     */
    public String store(MultipartFile image, String extension) {
        String normalized = extension == null ? "" : extension.toLowerCase(Locale.ROOT);

        if (!ALLOWED_EXTENSIONS.contains(normalized)) {
            throw new IllegalArgumentException(
                    "只支持 jpg / jpeg / png / gif / webp / bmp 格式的图片");
        }

        String datePath = LocalDate.now().format(DATE_PATH);
        String fileName = IdUtils.next("IMG") + "." + normalized;
        Path directory = root().resolve(datePath);
        Path target = directory.resolve(fileName);

        try {
            Files.createDirectories(directory);
            image.transferTo(target.toFile());
        } catch (IOException exception) {
            log.error("本地图片保存失败：{}", target, exception);

            throw new RuntimeException("图片保存失败，请稍后重试");
        }

        return publicPrefix + "/" + datePath + "/" + fileName;
    }
}
