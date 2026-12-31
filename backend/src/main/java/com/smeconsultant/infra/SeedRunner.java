package com.smeconsultant.infra;

import com.smeconsultant.knowledge.KnowledgeService;
import com.smeconsultant.repo.CoreRepo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * 启动种子数据（幂等，仅在对应表为空时写入）：
 * <ul>
 *   <li>演示账号（admin / wangmgr / lisol / zhangpm）；</li>
 *   <li>3 篇演示知识库文档（评测指标说明 / 设备联网改造要求 / 申报材料准备清单）。</li>
 * </ul>
 */
@Component
@Order(20)
public class SeedRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SeedRunner.class);

    private final CoreRepo core;
    private final PasswordEncoder encoder;
    private final KnowledgeService knowledge;

    public SeedRunner(CoreRepo core, PasswordEncoder encoder, KnowledgeService knowledge) {
        this.core = core;
        this.encoder = encoder;
        this.knowledge = knowledge;
    }

    @Override
    public void run(ApplicationArguments args) {
        seedUsers();
        seedKnowledge();
    }

    private void seedUsers() {
        if (core.countUsers() > 0) {
            return;
        }
        core.insertUser("admin", encoder.encode("admin123"), "系统管理员", "ADMIN", "数字转型办公室");
        core.insertUser("wangmgr", encoder.encode("wang123"), "王建国", "CUSTOMER_MANAGER", "客户经理一部");
        core.insertUser("lisol", encoder.encode("li123"), "李文静", "SOLUTION_MANAGER", "解决方案部");
        core.insertUser("zhangpm", encoder.encode("zhang123"), "张立", "PROJECT_MANAGER", "项目管理部");
        log.info("seed: 已创建 4 个演示账号（admin/wangmgr/lisol/zhangpm）");
    }

    private void seedKnowledge() {
        if (knowledge.count() > 0) {
            return;
        }
        knowledge.addText("数字化转型评测指标说明（演示）", "评测指标", """
                本说明为演示规则（rules-v1），用于解释系统内诊断等级与评分的计算口径。
                评测总分满分 100 分，由四个一级指标组成：
                1. 数字化基础（20 分）：厂区网络覆盖、生产设备数字化率、信息安全基础措施、专职IT/信息化人员；
                2. 经营管理数字化（25 分）：财务管理系统、办公协同（OA/IM）、进销存/ERP 覆盖、客户管理（CRM）、电商与线上营销；
                3. 生产制造数字化（35 分）：生产设备联网率、生产管理系统（MES）、仓储管理（WMS/条码）、质量管理数字化、生产数据看板与分析；
                4. 数据集成与安全（20 分）：系统间数据集成、数据备份机制、网络安全防护、数据分析应用。
                诊断等级区间：一级 0–44 分（起步阶段）；二级 45–59 分（规范级）；三级 60–79 分（集成级）；四级 80–100 分（引领级）。
                解决方案智能生成准入规则：仅当诊断等级低于二级（即一级）时才允许智能生成解决方案；达到二级及以上时系统会拒绝智能生成，但允许人工上传方案。
                """, null);
        knowledge.addText("设备联网改造要求（演示）", "改造指引", """
                面向中小企业的设备联网与数字化改造要求（演示口径）：
                1. 产线设备数字化：关键设备建立数字化台账，核心工序实现电子化记录与状态跟踪，设备运行数据可查询、可导出；
                2. 产线设备联网化：完成关键设备联网改造，设备数据可采集上传，设备联网率达到方案目标要求；
                3. 网络设施及安全：部署基础网络与安全防护，划分办公与生产网络，建立账号权限管理与定期数据备份机制；
                4. 改造路径建议：先完成现状梳理与主数据规范（物料、客户、供应商编码），再分阶段上线进销存、生产管理等核心模块，最后打通系统间集成并建设数据看板。
                """, null);
        knowledge.addText("申报材料准备清单（演示）", "申报流程", """
                数字化转型项目申报材料准备清单（演示口径）：
                1. 统一社会信用代码：必填，1–30 位字母或数字；填写后回写企业主档，同一企业所有关联项目共用。
                2. 申报书：系统按模板自动填充企业名称、信用代码、行业、注册地址、员工人数、联系人、调研日期等字段，并由 AI 生成企业基本情况、改造前信息化情况、本次改造概述、经济社会效益、佐证材料说明、转型蓝图与实施计划等章节；生成后需人工审核。
                3. 附件材料：最多上传 5 个附件（pdf / doc / docx / ppt / pptx，单个不超过 50MB）；系统生成的申报书草稿不占用 5 个附件额度。
                4. 流程前提：申报书环节需先完成解决方案（智能生成或人工上传均可）。
                5. 报告修改：可在 AI 助手中上传诊断报告或申报书草稿，用“润色、改写、扩写、总结、排版”等指令进行修改，修改结果需人工确认。
                """, null);
        log.info("seed: 已初始化为演示知识库文档 3 篇");
    }
}
