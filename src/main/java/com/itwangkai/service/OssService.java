package com.itwangkai.service;

import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSClientBuilder;
import com.aliyun.oss.model.ObjectMetadata;
import com.itwangkai.config.OssProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

@Service
public class OssService {

    @Autowired
    private OssProperties ossProperties;

    /**
     * OSS 是否配置完整。
     *
     * <p>供上传接口决定走 OSS 还是本地存储：没配凭据时不该直接报错，
     * 演示环境应该还能上传图片。
     */
    public boolean configured() {
        return ossProperties.configured();
    }

    /**
     * 上传图片到 OSS，返回可访问的图片地址
     */
    public String upload(MultipartFile image, String extension) {
        if (!ossProperties.configured()) {
            throw new RuntimeException(
                    "请先配置 OSS_ACCESS_KEY_ID、OSS_ACCESS_KEY_SECRET、OSS_ENDPOINT、OSS_BUCKET 环境变量");
        }

        String datePath = LocalDate.now().format(
                DateTimeFormatter.ofPattern("yyyy/MM"));

        // 根前缀可配（aliyun.oss.key-prefix），默认 uploads/；
        // 年月分层保留，避免单目录堆太多对象
        String key = ossProperties.objectKeyPrefix() + datePath + "/"
                + System.currentTimeMillis()
                + "-" + (int) (Math.random() * 10000)
                + "." + extension;

        OSS ossClient = new OSSClientBuilder().build(
                ossProperties.getEndpoint(),
                ossProperties.getAccessKeyId(),
                ossProperties.getAccessKeySecret());

        try {
            ObjectMetadata metadata = new ObjectMetadata();
            metadata.setContentType(image.getContentType());

            ossClient.putObject(
                    ossProperties.getBucketName(), key, image.getInputStream(), metadata);
        } catch (IOException exception) {
            throw new RuntimeException("图片上传 OSS 失败：" + exception.getMessage(), exception);
        } finally {
            ossClient.shutdown();
        }

        String urlPrefix = ossProperties.getUrlPrefix();

        if (urlPrefix != null) {
            return urlPrefix + "/" + key;
        }

        return "https://" + ossProperties.getBucketName()
                + "." + ossProperties.host() + "/" + key;
    }
}
