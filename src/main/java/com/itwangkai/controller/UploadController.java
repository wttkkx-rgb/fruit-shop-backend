package com.itwangkai.controller;

import com.itwangkai.pojo.Result;
import com.itwangkai.service.OssService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
public class UploadController {

    @Autowired
    private OssService ossService;

    @PostMapping("/upload")
    public Result upload(@RequestParam("image") MultipartFile image) {
        if (image == null || image.isEmpty()) {
            return Result.error("请选择要上传的图片");
        }

        String originalFilename =
                image.getOriginalFilename() == null ? "" : image.getOriginalFilename();

        String extension = originalFilename.contains(".")
                ? originalFilename.substring(originalFilename.lastIndexOf('.') + 1)
                : "png";

        return Result.success(ossService.upload(image, extension));
    }
}
