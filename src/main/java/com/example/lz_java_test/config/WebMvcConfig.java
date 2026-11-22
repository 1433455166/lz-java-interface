package com.example.lz_java_test.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.lang.NonNull;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 静态资源映射配置。
 * <p>
 * 通过 /res/** 前缀即可通过 URL 直接访问资源文件，例如：
 * <pre>
 *   http://localhost:731/res/images/cat.png      -> {upload-dir}/images/cat.png
 *   http://localhost:731/res/audio/music.mp3     -> {upload-dir}/audio/music.mp3
 *   http://localhost:731/res/data/test.json      -> {upload-dir}/data/test.json
 * </pre>
 * 当本地磁盘目录中没有对应文件时，会回退到 classpath:/static/ 下查找，
 * 因此把文件放进 src/main/resources/static/ 同样可以通过 /res/** 访问。
 */
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    @Value("${app.resource.upload-dir:uploads}")
    private String uploadDir;

    @Override
    public void addResourceHandlers(@NonNull ResourceHandlerRegistry registry) {
        Path dir = Paths.get(uploadDir).toAbsolutePath().normalize();
        File folder = dir.toFile();
        if (!folder.exists()) {
            folder.mkdirs();
        }

        registry.addResourceHandler("/res/**")
                .addResourceLocations(
                        "file:" + dir.toString().replace('\\', '/') + "/",
                        "classpath:/static/")
                .setCachePeriod(3600);
    }
}
