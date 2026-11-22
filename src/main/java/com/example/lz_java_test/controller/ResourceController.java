package com.example.lz_java_test.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 资源接口：上传、列表、删除。
 * <p>
 * 上传后返回可直接访问的资源 URL，例如：
 * <pre>
 *   POST http://localhost:731/lz-api/resources/upload  (form-data: file)
 *   -> { "url": "http://localhost:731/res/images/cat.png", ... }
 *
 *   GET http://localhost:731/res/images/cat.png  即可获取图片/音频/JSON 等资源
 * </pre>
 */
@RestController
@RequestMapping("/lz-api/resources")
public class ResourceController {

    @Value("${app.resource.upload-dir:uploads}")
    private String uploadDir;

    /** 允许上传的扩展名白名单 */
    private static final List<String> ALLOWED_EXTENSIONS = List.of(
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "ico", "svg",            // 图片
            "mp3", "wav", "ogg", "flac", "aac", "m4a", "wma",                    // 音频
            "mp4", "avi", "mov", "mkv", "webm",                                  // 视频
            "json", "txt", "xml", "csv", "html", "css", "js", "md", "pdf"        // 文本/文档
    );

    /**
     * 上传资源文件（form-data，key 为 file）
     * 可选参数 subdir：保存到子目录，例如 images、audio、data
     */
    @PostMapping("/upload")
    public ResponseEntity<Map<String, Object>> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "subdir", required = false, defaultValue = "") String subdir) {

        Map<String, Object> result = new LinkedHashMap<>();

        if (file == null || file.isEmpty()) {
            result.put("success", false);
            result.put("message", "请选择要上传的文件 (form-data, key=file)");
            return ResponseEntity.badRequest().body(result);
        }

        String originalFilename = file.getOriginalFilename() == null ? "unknown" : file.getOriginalFilename();
        String originalName = StringUtils.cleanPath(originalFilename);
        String ext = getExtension(originalName);
        if (!ALLOWED_EXTENSIONS.contains(ext.toLowerCase())) {
            result.put("success", false);
            result.put("message", "不支持的文件类型: " + ext
                    + "，允许的类型: " + ALLOWED_EXTENSIONS);
            return ResponseEntity.badRequest().body(result);
        }

        try {
            // 用 UUID 重命名，避免重名/路径穿越
            String fileName = UUID.randomUUID().toString().replace("-", "") + "." + ext;

            Path targetDir = Paths.get(uploadDir, subdir).toAbsolutePath().normalize();
            Files.createDirectories(targetDir);

            Path target = targetDir.resolve(fileName).normalize();
            // 防止路径穿越：目标必须在根目录之下
            Path root = Paths.get(uploadDir).toAbsolutePath().normalize();
            if (!target.startsWith(root)) {
                result.put("success", false);
                result.put("message", "非法的目录参数: " + subdir);
                return ResponseEntity.badRequest().body(result);
            }

            try (var in = file.getInputStream()) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }

            // 相对于根目录的路径，拼出 /res/xxx 形式的访问路径
            String relativePath = root.relativize(target).toString().replace('\\', '/');
            String url = ServletUriComponentsBuilder.fromCurrentContextPath()
                    .path("/res/").path(relativePath)
                    .toUriString();

            result.put("success", true);
            result.put("message", "上传成功");
            result.put("url", url);          // 直接访问该 URL 即可获取资源
            result.put("resourcePath", "/res/" + relativePath);
            result.put("originalName", originalName);
            result.put("size", file.getSize());
            return ResponseEntity.status(HttpStatus.CREATED).body(result);

        } catch (IOException e) {
            result.put("success", false);
            result.put("message", "上传失败: " + e.getMessage());
            return ResponseEntity.internalServerError().body(result);
        }
    }

    /**
     * 列出资源根目录（含子目录）下所有资源及其访问 URL
     */
    @GetMapping("/list")
    public ResponseEntity<Map<String, Object>> list(
            @RequestParam(value = "subdir", required = false, defaultValue = "") String subdir) {

        Map<String, Object> result = new LinkedHashMap<>();
        Path root = Paths.get(uploadDir).toAbsolutePath().normalize();
        Path dir = root.resolve(subdir).normalize();
        if (!dir.startsWith(root) || !Files.isDirectory(dir)) {
            result.put("success", false);
            result.put("message", "目录不存在: " + subdir);
            return ResponseEntity.badRequest().body(result);
        }

        List<Map<String, Object>> files = new ArrayList<>();
        try (var stream = Files.walk(dir)) {
            stream.filter(Files::isRegularFile).forEach(p -> {
                String relativePath = root.relativize(p).toString().replace('\\', '/');
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("name", p.getFileName().toString());
                item.put("url", "/res/" + relativePath);
                try {
                    item.put("size", Files.size(p));
                } catch (IOException ignored) {
                }
                files.add(item);
            });
        } catch (IOException e) {
            result.put("success", false);
            result.put("message", "读取目录失败: " + e.getMessage());
            return ResponseEntity.internalServerError().body(result);
        }

        result.put("success", true);
        result.put("baseUrl", "/res/");
        result.put("count", files.size());
        result.put("files", files);
        return ResponseEntity.ok(result);
    }

    /**
     * 删除资源
     */
    @DeleteMapping("/delete")
    public ResponseEntity<Map<String, Object>> delete(@RequestParam("path") String path) {
        Map<String, Object> result = new LinkedHashMap<>();
        Path root = Paths.get(uploadDir).toAbsolutePath().normalize();
        Path target = root.resolve(path.replaceFirst("^/res/", "")).normalize();
        if (!target.startsWith(root)) {
            result.put("success", false);
            result.put("message", "非法路径: " + path);
            return ResponseEntity.badRequest().body(result);
        }
        try {
            boolean deleted = Files.deleteIfExists(target);
            result.put("success", deleted);
            result.put("message", deleted ? "删除成功" : "文件不存在: " + path);
            return ResponseEntity.ok(result);
        } catch (IOException e) {
            result.put("success", false);
            result.put("message", "删除失败: " + e.getMessage());
            return ResponseEntity.internalServerError().body(result);
        }
    }

    private String getExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1);
    }
}
