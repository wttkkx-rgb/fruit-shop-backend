package com.itwangkai.controller;

import com.itwangkai.pojo.Result;
import com.itwangkai.service.LocalFileStorageService;
import com.itwangkai.service.OssService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 上传接口的通道选择与扩展名校验回归。
 *
 * <p>原来只有 OSS 一条通道，没配凭据就直接失败；现在配了就传 OSS、没配就落本地。
 * 另外扩展名来自客户端的文件名，必须在进入任何通道之前按白名单拦下来。
 */
class UploadControllerTest {

    private OssService ossService;

    private LocalFileStorageService localFileStorageService;

    private UploadController controller;

    @BeforeEach
    void setUp() {
        ossService = mock(OssService.class);
        localFileStorageService = mock(LocalFileStorageService.class);

        controller = new UploadController();
        ReflectionTestUtils.setField(controller, "ossService", ossService);
        ReflectionTestUtils.setField(controller, "localFileStorageService", localFileStorageService);
    }

    private static MockMultipartFile file(String filename, String contentType) {
        return new MockMultipartFile("image", filename, contentType, new byte[]{1, 2, 3});
    }

    @Test
    void usesOssWhenConfigured() {
        when(ossService.configured()).thenReturn(true);
        when(ossService.upload(any(), eq("png"))).thenReturn("https://img.example.com/a.png");

        Result result = controller.upload(file("a.png", "image/png"));

        assertEquals(1, result.getCode());
        assertEquals("https://img.example.com/a.png", result.getData());
        verify(localFileStorageService, never()).store(any(), any());
    }

    @Test
    void fallsBackToLocalStorageWhenOssMissing() {
        when(ossService.configured()).thenReturn(false);
        when(localFileStorageService.store(any(), eq("png")))
                .thenReturn("/api/uploads/2026/10/IMG1.png");

        Result result = controller.upload(file("a.png", "image/png"));

        assertEquals(1, result.getCode());
        assertEquals("/api/uploads/2026/10/IMG1.png", result.getData());
    }

    /** 没有扩展名时按 png 处理，不因为文件名奇怪就拒绝掉合法图片。 */
    @Test
    void missingExtensionDefaultsToPng() {
        when(ossService.configured()).thenReturn(false);
        when(localFileStorageService.store(any(), eq("png"))).thenReturn("/api/uploads/x.png");

        Result result = controller.upload(file("screenshot", "image/png"));

        assertEquals(1, result.getCode());
        verify(localFileStorageService).store(any(), eq("png"));
    }

    @Test
    void rejectsNonImageExtensionBeforeAnyStorage() {
        Result result = controller.upload(file("payload.html", "text/html"));

        assertEquals(0, result.getCode());
        assertEquals("只支持 jpg / jpeg / png / gif / webp / bmp 格式的图片", result.getMsg());
        verifyNoInteractions(ossService, localFileStorageService);
    }

    @Test
    void rejectsEmptyFile() {
        MockMultipartFile empty = new MockMultipartFile("image", "a.png", "image/png", new byte[0]);

        Result result = controller.upload(empty);

        assertEquals(0, result.getCode());
        assertEquals("请选择要上传的图片", result.getMsg());
        verifyNoInteractions(ossService, localFileStorageService);
    }
}
