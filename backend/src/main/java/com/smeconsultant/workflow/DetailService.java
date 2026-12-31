package com.smeconsultant.workflow;

import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.repo.FileRepo;
import com.smeconsultant.repo.Rows.EpListRow;
import com.smeconsultant.repo.Rows.EpRow;
import com.smeconsultant.repo.Rows.EnterpriseRow;
import com.smeconsultant.repo.Rows.FileItem;
import com.smeconsultant.repo.Rows.StageFileRow;
import com.smeconsultant.repo.Rows.SurveyRow;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 企业-项目详情聚合：状态、展示态、各环节文件（has_valid / missing_count）、
 * 最新得分、抽取结果、流转可用性。
 */
@Service
public class DetailService {

    private final CoreRepo core;
    private final FileRepo files;
    private final StatusService status;
    private final ScreeningService screening;
    private final InterviewService interview;

    public DetailService(CoreRepo core, FileRepo files, StatusService status,
                         ScreeningService screening, InterviewService interview) {
        this.core = core;
        this.files = files;
        this.status = status;
        this.screening = screening;
        this.interview = interview;
    }

    public Map<String, Object> detail(long epId) {
        EpRow ep = core.getEp(epId)
                .orElseThrow(() -> new BizException(ErrorCodes.TASK_NOT_FOUND, "企业项目不存在"));
        EnterpriseRow ent = core.getEnterprise(ep.enterpriseId()).orElse(null);
        var policy = core.findPolicy(ep.policyProjectId()).orElse(null);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", ep.id());
        out.put("enterprise", ent);
        out.put("policy", policy);
        out.put("surveyDate", ep.surveyDate());
        out.put("digitalStage", ep.digitalStage());
        out.put("willingness", ep.willingness());
        out.put("priority", ep.priority());
        out.put("existingSystem", ep.existingSystem());
        out.put("conclusion", ep.screeningConclusion());
        out.put("conclusionEffective", status.conclusionEffective(ep));
        out.put("diagnosisLevel", ep.diagnosisLevel());
        String st = status.statusOf(epId);
        out.put("status", st);

        // 各环节文件
        Map<String, List<FileItem>> stages = new LinkedHashMap<>();
        Map<String, Boolean> hasValid = new LinkedHashMap<>();
        Map<String, Integer> missingCount = new LinkedHashMap<>();
        for (String stage : List.of("screening", "interview", "solution", "declaration")) {
            List<StageFileRow> all = files.listByStage(epId, stage, null);
            List<FileItem> items = new ArrayList<>();
            int missing = 0;
            boolean valid = false;
            for (StageFileRow f : all) {
                boolean current = files.current(epId, f.stage(), f.kind())
                        .map(c -> c.id().equals(f.id())).orElse(false);
                items.add(new FileItem(f.id(), f.stage(), f.kind(), f.source(), f.fileName(),
                        f.mime(), f.sizeBytes(), f.effectiveAt(), current,
                        f.missingReason()));
                if (Boolean.TRUE.equals(f.fileMissing())) {
                    missing++;
                } else {
                    valid = true;
                }
            }
            stages.put(stage, items);
            hasValid.put(stage, valid);
            missingCount.put(stage, missing);
        }
        out.put("stages", stages);
        out.put("hasValid", hasValid);
        out.put("missingCount", missingCount);

        // 流转可用性（后端单一判定，前端只渲染）
        boolean canInterview = files.hasCurrent(epId, "screening", "form")
                && "INTERVIEW".equals(ep.screeningConclusion());
        out.put("canEnterInterview", canInterview);
        out.put("canEnterSolution", files.hasCurrent(epId, "interview", "report"));
        out.put("canEnterDeclaration", files.hasCurrentAnyKind(epId, "solution"));
        out.put("canGenerateSolution", canGenerate(epId, ep));

        // 最新得分与抽取
        SurveyRow survey = interview.latestSurvey(epId);
        if (survey != null) {
            out.put("latestSurvey", Map.of(
                    "totalScore", survey.totalScore(),
                    "level", survey.level() == null ? "无等级" : survey.level(),
                    "ruleVersion", survey.ruleVersion(),
                    "detail", GenSupport.Jsons.read(survey.detailJson())));
        }
        out.put("screeningExtract", screening.latestExtract(epId));
        return out;
    }

    private boolean canGenerate(long epId, EpRow ep) {
        if (!files.hasCurrent(epId, "interview", "report")) return false;
        return ep.diagnosisLevel() != null && "一级".equals(ep.diagnosisLevel());
    }

    public Map<String, Object> list(String statusFilter, String policyType, String q,
                                    int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        int offset = Math.max(page, 0) * safeSize;
        List<EpListRow> rows = core.listEps(statusFilter, policyType, q, offset, safeSize);
        long total = core.countEps(statusFilter, policyType, q);
        return Map.of("total", total, "items", rows);
    }
}
