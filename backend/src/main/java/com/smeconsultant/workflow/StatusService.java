package com.smeconsultant.workflow;

import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.repo.FileRepo;
import com.smeconsultant.repo.Rows.EpRow;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * 状态推导与流转门槛（确定性代码；口径见 docs/01-看板口径说明.md）。
 * 状态 = 最远完成环节倒序：申报书→已出申报书；方案→待出申报书；
 * 诊断报告→待出方案；初筛表→待诊断；否则待初筛（视图 v_ep_status 唯一实现）。
 */
@Service
public class StatusService {

    public static final String TO_SCREENING = "TO_SCREENING";
    public static final String TO_INTERVIEW = "TO_INTERVIEW";
    public static final String TO_SOLUTION = "TO_SOLUTION";
    public static final String TO_DECLARATION = "TO_DECLARATION";
    public static final String DECLARED = "DECLARED";

    private final FileRepo files;
    private final CoreRepo core;
    private final JdbcClient jdbc;

    public StatusService(FileRepo files, CoreRepo core, JdbcClient jdbc) {
        this.files = files;
        this.core = core;
        this.jdbc = jdbc;
    }

    /** 状态（展示/看板唯一口径来源：v_ep_status 视图）。 */
    public String statusOf(long epId) {
        return jdbc.sql("SELECT status FROM v_ep_status WHERE enterprise_project_id = ?")
                .param(epId).query(String.class).optional().orElse(TO_SCREENING);
    }

    /** 展示态：初筛结论为空时兜底为“约深度访谈”（仅展示层，不写库）。 */
    public String conclusionEffective(EpRow ep) {
        return ep.screeningConclusion() == null ? "INTERVIEW" : ep.screeningConclusion();
    }

    /** 初筛 → 深度访谈：初筛表已上传 且 结论=约深度访谈（不允许跳过）。 */
    public void requireCanEnterInterview(long epId) {
        if (!files.hasCurrent(epId, "screening", "form")) {
            throw new BizException(ErrorCodes.SCREENING_NOT_FOR_INTERVIEW,
                    "请先上传初筛调研表并完成识别后再进入深度访谈");
        }
        EpRow ep = core.getEp(epId).orElseThrow();
        if (!"INTERVIEW".equals(ep.screeningConclusion())) {
            throw new BizException(ErrorCodes.SCREENING_NOT_FOR_INTERVIEW,
                    "初筛结论为“暂不跟进”，无法进入深度访谈");
        }
    }

    /** 深度访谈 → 解决方案：必须已有诊断报告（不允许跳过）。 */
    public void requireCanEnterSolution(long epId) {
        if (!files.hasCurrent(epId, "interview", "report")) {
            throw new BizException(ErrorCodes.DIAGNOSIS_MISSING,
                    "请先完成深度访谈并生成含等级的诊断报告",
                    Map.of("reason", "NO_REPORT"));
        }
    }

    /** 解决方案 → 申报书：必须有解决方案。 */
    public void requireCanEnterDeclaration(long epId) {
        if (!files.hasCurrentAnyKind(epId, "solution")) {
            throw new BizException(ErrorCodes.STAGE_PREREQ_UNMET,
                    "请先完成解决方案（智能生成或上传）后再填报申报书",
                    Map.of("stage", "declaration", "reason", "SOLUTION_MISSING"));
        }
    }

    /** 智能生成准入：诊断等级存在且 < 二级（独立 gate；前端禁用与后端拦截共用）。 */
    public void requireGenerationAllowed(long epId) {
        if (!files.hasCurrent(epId, "interview", "report")) {
            throw new BizException(ErrorCodes.DIAGNOSIS_MISSING,
                    "请先完成深度访谈并生成含等级的诊断报告",
                    Map.of("reason", "NO_REPORT"));
        }
        EpRow ep = core.getEp(epId).orElseThrow();
        if (ep.diagnosisLevel() == null) {
            throw new BizException(ErrorCodes.DIAGNOSIS_MISSING,
                    "诊断报告未识别出等级，请到深度访谈重新识别并生成报告",
                    Map.of("reason", "LEVEL_UNKNOWN"));
        }
        if (!"一级".equals(ep.diagnosisLevel())) {
            throw new BizException(ErrorCodes.DIAGNOSIS_LEVEL_GTE_2,
                    "诊断结果已达到二级（规范级），暂不提供二级及以上等级的解决方案智能生成",
                    Map.of("diagnosisLevel", ep.diagnosisLevel()));
        }
    }
}
