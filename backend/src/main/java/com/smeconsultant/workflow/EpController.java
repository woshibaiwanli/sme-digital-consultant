package com.smeconsultant.web;

import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.repo.TaskRepo;
import com.smeconsultant.repo.Rows.TaskRow;
import com.smeconsultant.service.DeclarationService;
import com.smeconsultant.service.FileService;
import com.smeconsultant.service.InterviewService;
import com.smeconsultant.service.ScreeningService;
import com.smeconsultant.service.SolutionService;
import com.smeconsultant.service.TaskService;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * 四步流程接口：初筛 → 深度访谈 → 解决方案 → 申报书 + 文件下载/删除。
 * 所有流转门槛在后端独立校验（绕过前端直调接口必须被拦）。
 */
@RestController
public class EpController {

    private final ScreeningService screening;
    private final InterviewService interview;
    private final SolutionService solution;
    private final DeclarationService declaration;
    private final FileService fileService;
    private final TaskRepo tasks;
    private final TaskService taskService;
    private final CoreRepo core;

    public EpController(ScreeningService screening, InterviewService interview,
                        SolutionService solution, DeclarationService declaration,
                        FileService fileService, TaskRepo tasks, TaskService taskService,
                        CoreRepo core) {
        this.screening = screening;
        this.interview = interview;
        this.solution = solution;
        this.declaration = declaration;
        this.fileService = fileService;
        this.tasks = tasks;
        this.taskService = taskService;
        this.core = core;
    }

    // ---- 初筛 ----
    @PostMapping("/api/enterprise-projects/{id}/screening/file")
    public Map<String, Object> uploadScreening(@PathVariable long id,
                                               @RequestParam("file") MultipartFile file,
                                               Authentication auth) throws Exception {
        return screening.upload(id, file, userId(auth));
    }

    public record ScreeningFields(String name, String address, String employees, String yearOutput,
                                  String industry, String surveyDate, String contact,
                                  String digitalStage, String willingness, String systems,
                                  String priority, String conclusion, String remark) {}

    @PatchMapping("/api/enterprise-projects/{id}/screening/fields")
    public Map<String, Object> applyScreening(@PathVariable long id,
                                              @RequestBody ScreeningFields body,
                                              Authentication auth) throws Exception {
        screening.applyFields(id, com.smeconsultant.service.GenSupport.Jsons.read(
                        new tools.jackson.databind.ObjectMapper().writeValueAsString(body)),
                userId(auth));
        return Map.of("ok", true);
    }

    // ---- 深度访谈 ----
    @PostMapping("/api/enterprise-projects/{id}/interview/file")
    public Map<String, Object> uploadSurvey(@PathVariable long id,
                                            @RequestParam("file") MultipartFile file,
                                            Authentication auth) throws Exception {
        return interview.upload(id, file, userId(auth));
    }

    @PostMapping("/api/enterprise-projects/{id}/interview/report")
    public Map<String, Object> generateReport(@PathVariable long id, Authentication auth) throws Exception {
        long taskId = interview.generateReport(id, userId(auth));
        return Map.of("taskId", taskId);
    }

    // ---- 解决方案 ----
    @PostMapping("/api/enterprise-projects/{id}/solution/generate")
    public Map<String, Object> generateSolution(@PathVariable long id, Authentication auth) throws Exception {
        long taskId = solution.generate(id, userId(auth));
        return Map.of("taskId", taskId);
    }

    @PostMapping("/api/enterprise-projects/{id}/solution/file")
    public Map<String, Object> uploadSolution(@PathVariable long id,
                                              @RequestParam("file") MultipartFile file,
                                              Authentication auth) throws Exception {
        return solution.upload(id, file, userId(auth));
    }

    // ---- 申报书 ----
    public record CreditBody(String creditCode) {}

    @PatchMapping("/api/enterprise-projects/{id}/declaration/credit-code")
    public Map<String, Object> setCreditCode(@PathVariable long id, @RequestBody CreditBody body,
                                             Authentication auth) throws Exception {
        declaration.setCreditCode(id, body.creditCode(), userId(auth));
        return Map.of("ok", true);
    }

    @PostMapping("/api/enterprise-projects/{id}/declaration/generate")
    public Map<String, Object> generateDeclaration(@PathVariable long id, Authentication auth) throws Exception {
        long taskId = declaration.generate(id, userId(auth));
        return Map.of("taskId", taskId);
    }

    @PostMapping("/api/enterprise-projects/{id}/declaration/files")
    public Map<String, Object> uploadDeclarationFiles(@PathVariable long id,
                                                      @RequestParam("files") List<MultipartFile> files,
                                                      Authentication auth) throws Exception {
        List<Long> ids = declaration.uploadAttachments(id, files, userId(auth));
        return Map.of("fileIds", ids);
    }

    // ---- 文件下载/预览/删除 ----
    @GetMapping("/api/enterprise-projects/{id}/files/{fileId}/download")
    public ResponseEntity<ByteArrayResource> download(@PathVariable long id,
                                                      @PathVariable long fileId) throws Exception {
        byte[] bytes = fileService.readFile(fileId);
        var f = fileService.getFile(fileId);
        String name = URLEncoder.encode(f.fileName(), StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + name)
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(new ByteArrayResource(bytes));
    }

    @GetMapping("/api/enterprise-projects/{id}/files/{fileId}/preview")
    public ResponseEntity<ByteArrayResource> preview(@PathVariable long id,
                                                     @PathVariable long fileId) throws Exception {
        byte[] bytes = fileService.readFile(fileId);
        var f = fileService.getFile(fileId);
        MediaType mt = f.mime() != null && f.mime().isBlank() ? MediaType.APPLICATION_OCTET_STREAM
                : MediaType.parseMediaType(f.mime());
        return ResponseEntity.ok().contentType(mt).body(new ByteArrayResource(bytes));
    }

    @DeleteMapping("/api/enterprise-projects/{id}/files/{fileId}")
    public Map<String, Object> deleteFile(@PathVariable long id, @PathVariable long fileId,
                                          Authentication auth) throws Exception {
        fileService.delete(fileId, userId(auth));
        return Map.of("ok", true);
    }

    // ---- 任务 ----
    @GetMapping("/api/tasks/{id}")
    public TaskRow task(@PathVariable long id) {
        return tasks.find(id).orElseThrow(() ->
                new com.smeconsultant.common.BizException(com.smeconsultant.common.ErrorCodes.TASK_NOT_FOUND,
                        "任务不存在或已被清理"));
    }

    @PostMapping("/api/tasks/{id}/retry")
    public Map<String, Object> retryTask(@PathVariable long id, Authentication auth) throws Exception {
        long newId = taskService.retry(id, userId(auth));
        return Map.of("taskId", newId);
    }

    private Long userId(Authentication auth) {
        return core.findUser(auth.getName()).map(u -> u.id()).orElse(null);
    }
}
