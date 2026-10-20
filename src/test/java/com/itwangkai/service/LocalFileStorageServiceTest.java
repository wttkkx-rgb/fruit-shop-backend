package com.itwangkai.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 本地图片存储的回归。
 *
 * <p>本次改动之前，OSS 没配凭据时 {@code /upload} 直接抛异常，
 * 「新增商品」「改头像」两条主流程在没有云存储的机器上完全走不通。
 *
 * <p>这里钉死三件事：
 * <ol>
 *   <li>文件真的落到 {@code app.upload.local-dir} 下，返回的地址能被前端直接使用；</li>
 *   <li>扩展名不在白名单就拒绝（{@code .html} / {@code .svg} 传上来等于存储型 XSS）；</li>
 *   <li>落盘文件名<b>完全由服务端生成</b>，客户端给 {@code ../../evil.png} 也穿越不出去。</li>
 * </ol>
 */
class LocalFileStorageServiceTest {

    @TempDir
    Path tempDir;

    private LocalFileStorageService service;

    @BeforeEach
    void setUp() {
        service = new LocalFileStorageService();
        ReflectionTestUtils.setField(service, "localDir", tempDir.toString());
        ReflectionTestUtils.setField(service, "publicPrefix", "/api/uploads");
    }

    private static Stream<Path> walk(Path root) {
        try {
            return Files.walk(root).filter(Files::isRegularFile);
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static MockMultipartFile png(String filename) {
        return new MockMultipartFile("image", filename, "image/png",
                new byte[]{(byte) 0x89, 'P', 'N', 'G'});
    }

    @Test
    void storesFileUnderDateDirectoryAndReturnsPublicUrl() {
        String url = service.store(png("apple.png"), "png");

        String datePath = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy/MM"));
        assertTrue(url.startsWith("/api/uploads/" + datePath + "/IMG"), url);
        assertTrue(url.endsWith(".png"), url);

        Path stored = service.root()
                .resolve(datePath)
                .resolve(url.substring(url.lastIndexOf('/') + 1));
        assertTrue(Files.exists(stored), stored.toString());
        assertEquals(4, stored.toFile().length());
    }

    /** 大写的扩展名要能落成小写文件名，不然 nginx 的 MIME 判定会拿到 PNG。 */
    @Test
    void extensionIsLowercased() {
        String url = service.store(png("photo.PNG"), "PNG");

        assertTrue(url.endsWith(".png"), url);
    }

    @Test
    void rejectsExtensionOutsideWhitelist() {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> service.store(png("evil.html"), "html"));

        assertTrue(exception.getMessage().contains("jpg"), exception.getMessage());
        assertTrue(walk(tempDir).findAny().isEmpty(), "不该写出任何文件");
    }

    /** 客户端提供的文件名一律不用，路径穿越无从下手。 */
    @Test
    void ignoresClientSuppliedFilename() {
        String url = service.store(png("../../application.properties"), "png");

        String name = url.substring(url.lastIndexOf('/') + 1);
        assertFalse(name.contains(".."), name);
        assertTrue(name.startsWith("IMG"), name);

        List<Path> files = walk(tempDir).toList();
        assertEquals(1, files.size(), "只应写一个文件：" + files);
        assertTrue(files.get(0).startsWith(service.root()), "文件必须落在根目录内：" + files.get(0));
    }

    @Test
    void supportsIsCaseInsensitiveAndRejectsOthers() {
        assertTrue(LocalFileStorageService.supports("PNG"));
        assertTrue(LocalFileStorageService.supports("jpeg"));
        assertFalse(LocalFileStorageService.supports("svg"));
        assertFalse(LocalFileStorageService.supports("html"));
        assertFalse(LocalFileStorageService.supports(null));
    }
}
