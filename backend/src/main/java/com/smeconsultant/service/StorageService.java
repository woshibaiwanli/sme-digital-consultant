package com.smeconsultant.service;

import com.smeconsultant.config.AppProperties;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * 本地磁盘存储（uploads/{epId|assistant}/{stage}/…），接口留出后续换对象存储的扩展点。
 */
@Service
public class StorageService {

    private final Path root;

    public StorageService(AppProperties props) {
        this.root = Path.of(props.storageDir()).toAbsolutePath().normalize();
    }

    /** 保存上传文件，返回相对 root 的 storage key。 */
    public String save(Long epId, String scope, MultipartFile file) {
        String safeName = sanitize(file.getOriginalFilename());
        String dir = epId == null ? "assistant/" + scope
                : "ep" + epId + "/" + scope;
        String dateDir = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        String key = dir + "/" + dateDir + "/" + UUID.randomUUID().toString().replace("-", "").substring(0, 8)
                + "_" + safeName;
        Path target = root.resolve(key).normalize();
        if (!target.startsWith(root)) {
            throw new IllegalArgumentException("非法存储路径");
        }
        try {
            Files.createDirectories(target.getParent());
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return key;
    }

    /** 由后端生成的文件落盘。 */
    public String saveBytes(Long epId, String scope, String fileName, byte[] bytes) {
        String safeName = sanitize(fileName);
        String dir = epId == null ? "assistant/" + scope : "ep" + epId + "/" + scope;
        String dateDir = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        String key = dir + "/" + dateDir + "/" + UUID.randomUUID().toString().replace("-", "").substring(0, 8)
                + "_" + safeName;
        Path target = root.resolve(key).normalize();
        if (!target.startsWith(root)) {
            throw new IllegalArgumentException("非法存储路径");
        }
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, bytes);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return key;
    }

    public byte[] read(String storageKey) {
        Path p = root.resolve(storageKey).normalize();
        if (!p.startsWith(root)) {
            throw new IllegalArgumentException("非法存储路径");
        }
        try {
            return Files.readAllBytes(p);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public boolean exists(String storageKey) {
        Path p = root.resolve(storageKey).normalize();
        return p.startsWith(root) && Files.exists(p);
    }

    public boolean delete(String storageKey) {
        Path p = root.resolve(storageKey).normalize();
        if (!p.startsWith(root)) return false;
        try {
            return Files.deleteIfExists(p);
        } catch (IOException e) {
            return false;
        }
    }

    public static String sanitize(String name) {
        if (name == null) return "file";
        String n = name.replace('\\', '_').replace('/', '_')
                .replaceAll("[\\r\\n\\t]", "_")
                .replaceAll("\\.\\.", "_");
        return n.isBlank() ? "file" : n;
    }
}
