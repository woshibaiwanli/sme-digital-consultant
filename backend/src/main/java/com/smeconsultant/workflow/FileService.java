package com.smeconsultant.workflow;

import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.infra.StorageService;
import com.smeconsultant.repo.AiRepo;
import com.smeconsultant.repo.FileRepo;
import com.smeconsultant.repo.Rows.StageFileRow;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 文件校验与存储（类型白名单 + 大小 + 数量；服务端二次校验，不信任前端 MIME）。
 */
@Service
public class FileService {

    private final StorageService storage;
    private final FileRepo files;
    private final AiRepo aiRepo;

    public FileService(StorageService storage, FileRepo files, AiRepo aiRepo) {
        this.storage = storage;
        this.files = files;
        this.aiRepo = aiRepo;
    }

    public StageFileRow saveUpload(long epId, String stage, String kind, boolean participates,
                                   MultipartFile file, Set<String> allowedExt, long maxBytes,
                                   Long userId) {
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCodes.FILE_EMPTY, "请选择要上传的文件");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        String ext = extOf(name);
        if (!allowedExt.contains(ext)) {
            throw new BizException(ErrorCodes.FILE_FORMAT_UNSUPPORTED,
                    "文件格式不支持，请重新上传", List.of("allowed", allowedExt));
        }
        if (file.getSize() > maxBytes) {
            throw new BizException(ErrorCodes.FILE_SIZE_EXCEEDED,
                    "文件大小超过限制，请检查后重新上传");
        }
        String key;
        try {
            key = storage.save(epId, stage, file);
        } catch (Exception e) {
            throw new BizException(ErrorCodes.FILE_PARSE_FAILED, "文件保存失败，请重新上传");
        }
        long id = files.insert(epId, stage, kind, "upload", StorageService.sanitize(name),
                file.getContentType(), file.getSize(), key, userId, participates);
        aiRepo.log(userId, "UPLOAD", "stage_file", String.valueOf(id),
                "{\"stage\":\"%s\",\"kind\":\"%s\",\"size\":%d}".formatted(stage, kind, file.getSize()));
        return files.getFile(id).orElseThrow();
    }

    public StageFileRow saveGenerated(long epId, String stage, String kind, String fileName,
                                      byte[] bytes, Long userId) {
        String key = storage.saveBytes(epId, stage, fileName, bytes);
        long id = files.insert(epId, stage, kind, "generated", StorageService.sanitize(fileName),
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                bytes.length, key, userId, true);
        return files.getFile(id).orElseThrow();
    }

    public byte[] readFile(long fileId) {
        StageFileRow f = files.getFile(fileId)
                .orElseThrow(() -> new BizException(ErrorCodes.FILE_NOT_FOUND, "文件不存在或已被删除"));
        if (!storage.exists(f.storageKey())) {
            throw new BizException(ErrorCodes.FILE_NOT_FOUND, "文件不存在或已被删除");
        }
        try {
            return storage.read(f.storageKey());
        } catch (Exception e) {
            throw new BizException(ErrorCodes.FILE_NOT_FOUND, "文件读取失败");
        }
    }

    public StageFileRow getFile(long fileId) {
        return files.getFile(fileId)
                .orElseThrow(() -> new BizException(ErrorCodes.FILE_NOT_FOUND, "文件不存在或已被删除"));
    }

    /** 删除文件（二次确认由前端负责；删除后状态由视图自动回退）。 */
    public void delete(long fileId, Long userId) {
        StageFileRow f = getFile(fileId);
        boolean diskRemoved = storage.delete(f.storageKey());
        files.deleteFile(fileId);
        aiRepo.log(userId, "DELETE_FILE", "stage_file", String.valueOf(fileId),
                "{\"stage\":\"%s\",\"kind\":\"%s\",\"diskRemoved\":%s}"
                        .formatted(f.stage(), f.kind(), diskRemoved));
    }

    public static String extOf(String name) {
        int i = name.lastIndexOf('.');
        if (i < 0 || i == name.length() - 1) {
            return "";
        }
        return name.substring(i + 1).toLowerCase(Locale.ROOT);
    }

    // ---- 白名单 ----
    public static final Set<String> DOCX = Set.of("docx");
    public static final Set<String> DOC_DOCX = Set.of("doc", "docx");
    public static final Set<String> XLSX = Set.of("xlsx");
    public static final Set<String> DECLARATION_ATTACHMENT = Set.of("pdf", "doc", "docx", "ppt", "pptx");
    public static final Set<String> AUDIO = Set.of("wav", "mp3");

    public static final long MB = 1024L * 1024L;
}
