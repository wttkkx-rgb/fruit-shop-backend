package com.itwangkai.controller;

import com.itwangkai.pojo.Result;
import com.itwangkai.service.LocalFileStorageService;
import com.itwangkai.service.OssService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 图片上传。
 *
 * <p>两条通道，按配置自动选择：配了 OSS 就传 OSS，没配就落本地磁盘
 * （{@link LocalFileStorageService}，由 {@code /uploads/**} 映射出去）。
 * 原来没配 OSS 时这里直接抛「请先配置 OSS_ACCESS_KEY_ID…」，
 * 导致「新增商品」「改头像」在没有云存储的机器上完全不可用。
 *
 * <p>扩展名在进入任何一条通道之前就按白名单校验：它来自客户端提供的文件名，
 * 不校验就等于允许把 {@code .html} / {@code .svg} 传上来，变成存储型 XSS。
 */
@RestController
public class UploadController {

    private static final String DEFAULT_EXTENSION = "png";

    @Autowired
    private OssService ossService;

    @Autowired
    private LocalFileStorageService localFileStorageService;

    @PostMapping("/upload")
    public Result upload(@RequestParam("image") MultipartFile image) {
        if (image == null || image.isEmpty()) {
            return Result.error("请选择要上传的图片");
        }

        String extension = extensionOf(image.getOriginalFilename());

        if (!LocalFileStorageService.supports(extension)) {
            return Result.error("只支持 jpg / jpeg / png / gif / webp / bmp 格式的图片");
        }

        if (ossService.configured()) {
            return Result.success(ossService.upload(image, extension));
        }

        return Result.success(localFileStorageService.store(image, extension));
    }

    /** 从原始文件名里取扩展名，取不到时按 png 处理。 */
    private static String extensionOf(String originalFilename) {
        if (originalFilename == null) {
            return DEFAULT_EXTENSION;
        }

        int dot = originalFilename.lastIndexOf('.');

        if (dot < 0 || dot == originalFilename.length() - 1) {
            return DEFAULT_EXTENSION;
        }

        return originalFilename.substring(dot + 1);
    }
}
