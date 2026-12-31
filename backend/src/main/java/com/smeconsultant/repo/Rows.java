package com.smeconsultant.repo;

import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 查询行记录（JdbcClient DataClassRowMapper 目标）。
 */
public final class Rows {

    private Rows() {}

    public record UserRow(Long id, String username, String passwordHash, String displayName,
                          String role, String orgName, Boolean enabled) {}

    public record PolicyRow(Long id, String code, String name, String type, String region,
                            LocalDate startDate, LocalDate endDate, String description) {}

    public record EnterpriseRow(Long id, String name, String creditCode, String industry,
                                Integer employeeCount, String annualOutput,
                                String province, String city, String district, String address,
                                String contactName, String contactPhone) {}

    public record EpRow(Long id, Long enterpriseId, Long policyProjectId, LocalDate surveyDate,
                        String digitalStage, String willingness, String priority,
                        String existingSystem, String screeningConclusion, String diagnosisLevel,
                        LocalDateTime createdAt) {}

    /** 列表行：企业-项目 + 状态（来自 v_ep_status）。 */
    public record EpListRow(Long id, String enterpriseName, String creditCode, String industry,
                            String policyName, String policyType, String status,
                            String screeningConclusion, LocalDate surveyDate,
                            String diagnosisLevel, LocalDateTime createdAt) {}

    public record StageFileRow(Long id, Long enterpriseProjectId, String stage, String kind,
                               String source, String fileName, String mime, Long sizeBytes,
                               String storageKey, Integer versionNo, LocalDateTime effectiveAt,
                               Boolean fileMissing, Boolean participatesInStatus, String missingReason) {}

    public record TaskRow(Long id, String taskType, Long enterpriseProjectId, String bizRef,
                          String status, Integer progress, String stage, String errorCode,
                          String errorMsg, Boolean retryable, String inputHash, Integer attempts,
                          String resultJson, Long createdBy, LocalDateTime createdAt,
                          LocalDateTime startedAt, LocalDateTime finishedAt) {}

    public record SurveyRow(Long id, Long enterpriseProjectId, Integer totalScore, String level,
                            String ruleVersion, String detailJson, String errorsJson,
                            LocalDateTime createdAt) {}

    public record ConversationRow(Long id, Long enterpriseProjectId, Long ownerId, String title,
                                  Boolean deleted, LocalDateTime createdAt) {}

    public record MessageRow(Long id, Long conversationId, String role, String content,
                             Long taskId, String fileRef, LocalDateTime createdAt) {}

    public record FileGroup(String stage, List<FileItem> files) {}

    public record FileItem(Long id, String stage, String kind, String source, String fileName,
                           String mime, Long sizeBytes, LocalDateTime effectiveAt,
                           Boolean current, String missingReason) {}
}
