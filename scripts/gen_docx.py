#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""生成 5 类文档模板与 3 家虚构企业的初筛样例（M0-04）。

运行方式（任一）：
    "$TENCENT_DOCX_PYTHON" scripts/gen_docx.py     # 自带 python-docx 的解释器
    python scripts/gen_docx.py                     # 系统解释器需已安装 python-docx

产物写入 templates/；重复运行会覆盖同名文件（幂等）。
"""
import os

from docx import Document
from docx.shared import Pt

BASE = os.path.normpath(os.path.join(os.path.dirname(__file__), "..", "templates"))
UNCHECKED, CHECKED = "☐", "☑"


def save(doc: "Document", rel: str) -> None:
    path = os.path.join(BASE, rel)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    doc.save(path)
    print("saved:", os.path.relpath(path, os.path.join(BASE, "..")))


def checkbox(options, chosen=None):
    return "  ".join((CHECKED if o == chosen else UNCHECKED) + " " + o for o in options)


def field_table(doc, rows, widths=(120, 320)):
    t = doc.add_table(rows=len(rows), cols=2)
    t.style = "Table Grid"
    for i, (k, v) in enumerate(rows):
        t.cell(i, 0).text = k
        t.cell(i, 1).text = v
        for j, w in enumerate(widths):
            t.cell(i, j).width = Pt(w)
    return t


YEAR_OUTPUT = ["2000万以下（小微）", "2000万-5000万", "5000万-1亿", "1-5亿", "5亿以上"]
INDUSTRY = ["装备制造", "电子信息", "纺织服装", "新型建材", "生物医药",
            "食品加工", "化工新材料", "汽车零部件", "其他"]
DIGITAL_STAGE = ["无系统", "单点系统（孤岛）", "系统集成（打通）", "智能化（数据分析）"]
WILLINGNESS = ["高（主动想做）", "中（被政策推动）", "低（仅完成指标）"]
PRIORITY = ["A 优先跟进", "B 适时跟进", "C 暂缓"]
CONCLUSION = ["约深度访谈", "暂不跟进"]
SYSTEMS = ["已有ERP系统", "已有财务系统", "无系统", "其他：____"]


def screening_doc(data=None, out_rel="screening/初筛调研表-v1.docx"):
    """生成初筛调研表；data 为空时输出空白模板，否则输出已填写样例。"""
    d = data or {}
    doc = Document()
    doc.add_heading("初筛调研表（演示模板 V1.0）", 0)
    doc.add_paragraph(
        "填写说明：勾选项使用 ☑（空白样式 ☐）；文本项请如实填写。"
        "本表由客户经理填写，用于系统的 AI 字段抽取与人工校验测试。"
    )

    doc.add_heading("一、企业基本信息", 1)
    field_table(doc, [
        ("企业名称", d.get("name", "")),
        ("注册地址", d.get("address", "")),
        ("员工人数", d.get("employees", "")),
        ("年产值区间", checkbox(YEAR_OUTPUT, d.get("yearOutput"))),
        ("行业类型", checkbox(INDUSTRY, d.get("industry"))),
        ("调研日期", d.get("surveyDate", "")),
        ("客户联系人", d.get("contact", "")),
    ])

    doc.add_heading("二、数字化现状", 1)
    doc.add_paragraph("现有数字化基础（简述已上线系统、设备与数据情况）：")
    doc.add_paragraph(d.get("digitalBase", ""))
    field_table(doc, [
        ("数字化阶段", checkbox(DIGITAL_STAGE, d.get("digitalStage"))),
        ("改造意愿度", checkbox(WILLINGNESS, d.get("willingness"))),
        ("现有数字化系统", checkbox(SYSTEMS, d.get("systems"))),
    ])

    doc.add_heading("三、跟进判断", 1)
    field_table(doc, [
        ("优先级", checkbox(PRIORITY, d.get("priority"))),
        ("初筛结论", checkbox(CONCLUSION, d.get("conclusion"))),
        ("备注", d.get("remark", "")),
    ])
    doc.add_paragraph("模板版本：screening-v1 ｜ 本表内容为演示用途，全部信息虚构。")
    save(doc, out_rel)


def diagnosis_template():
    doc = Document()
    doc.add_heading("中小企业数字化转型诊断报告（模板 V1.0）", 0)
    doc.add_paragraph("说明：${var} 为系统变量占位符；${ai:*} 为 AI 生成段落占位符，生成后必须全部被替换，不得残留。")

    doc.add_heading("一、企业概况", 1)
    field_table(doc, [
        ("企业名称", "${enterpriseName}"),
        ("统一社会信用代码", "${creditCode}"),
        ("所属行业", "${industry}"),
        ("调研日期", "${surveyDate}"),
    ])

    doc.add_heading("二、评测得分", 1)
    doc.add_paragraph("总分：${totalScore} 分；诊断等级：${level}（规则版本 ${ruleVersion}）")
    t = doc.add_table(rows=5, cols=3)
    t.style = "Table Grid"
    head = ("一级指标", "满分", "得分")
    for j, h in enumerate(head):
        t.cell(0, j).text = h
    for i, (name, full, var) in enumerate([
        ("数字化基础", "20", "${d1Score}"),
        ("经营管理数字化", "25", "${d2Score}"),
        ("生产制造数字化", "35", "${d3Score}"),
        ("数据集成与安全", "20", "${d4Score}"),
    ], start=1):
        t.cell(i, 0).text = name
        t.cell(i, 1).text = full
        t.cell(i, 2).text = var

    doc.add_heading("三、优势亮点", 1)
    doc.add_paragraph("${ai:strengths}")
    doc.add_heading("四、主要短板", 1)
    doc.add_paragraph("${ai:gaps}")
    doc.add_heading("五、改进方向建议", 1)
    doc.add_paragraph("${ai:nextSteps}")
    doc.add_heading("六、总体评估", 1)
    doc.add_paragraph("${ai:overview}")
    doc.add_paragraph("报告生成时间：${generatedAt} ｜ 模板版本：diagnosis-v1 ｜ 规则版本：${ruleVersion}")
    save(doc, "diagnosis/诊断报告模板-v1.docx")


def solution_template(variant, out_rel):
    doc = Document()
    doc.add_heading(f"数字化转型解决方案——{variant}（模板 V1.0）", 0)
    doc.add_paragraph(
        "说明：企业名称、诊断日期、得分与等级为系统变量；其余章节为固定内容，"
        "按企业实际情况由解决方案经理微调后使用。"
    )
    doc.add_heading("一、企业现状", 1)
    field_table(doc, [
        ("企业名称", "${enterpriseName}"),
        ("诊断日期", "${diagnosisDate}"),
        ("评测总分", "${totalScore}"),
        ("诊断等级", "${level}"),
    ])
    doc.add_heading("二、总体思路", 1)
    fixed = {
        "已有ERP系统": "在现有 ERP 系统基础上，向生产、仓储、质量环节延伸，实现“业财一体、产销协同”，"
                       "避免重复建设；优先打通 ERP 与生产台账、库存数据。",
        "已有财务系统": "以现有财务系统为数据底座，逐步补齐进销存与生产管理，先实现“单点 → 集成”，"
                        "再推进业财一体化；同步建立主数据规范。",
        "无系统": "先建基础管理台账（电子化），再分步上线进销存与生产管理模块；优先选择轻量、"
                  "易维护的系统，避免一次性大投入。",
    }
    doc.add_paragraph(fixed[variant])
    doc.add_heading("三、实施路径（建议分期）", 1)
    for line in [
        "第一期（1–2 月）：现状梳理、主数据规范、基础系统选型与采购。",
        "第二期（3–5 月）：核心模块上线（进销存/生产台账），关键岗位培训。",
        "第三期（6–8 月）：与现有系统打通、数据看板建设、试运行与复盘。",
    ]:
        doc.add_paragraph("• " + line)
    doc.add_heading("四、预期成效", 1)
    for i, line in enumerate([
        "关键业务流程线上化，手工台账比例明显下降。",
        "库存与订单数据准确率提升，交付周期缩短。",
        "形成可延续的数字化改进机制。",
    ], start=1):
        doc.add_paragraph("%d）%s" % (i, line))
    doc.add_paragraph("模板版本：solution-v1（%s）" % variant)
    save(doc, out_rel)


def declaration_template():
    doc = Document()
    doc.add_heading("中小企业数字化转型项目申报书（演示模板 V1.0）", 0)
    doc.add_paragraph(
        "说明：系统已有字段以 ${var} 填充；标记 ${ai:*} 的段落由 AI 按提示词生成，"
        "生成后人工审核。行业使用变量 ${industry}，不得写死具体行业。"
    )
    doc.add_heading("一、企业基本信息", 1)
    field_table(doc, [
        ("企业名称", "${enterpriseName}"),
        ("统一社会信用代码", "${creditCode}"),
        ("所属行业", "${industry}"),
        ("注册地址", "${registeredAddress}"),
        ("员工人数", "${employeeCount} 人"),
        ("联系人 / 联系电话", "${contactName} / ${contactPhone}"),
        ("调研日期", "${surveyDate}"),
    ])
    sections = [
        ("二、企业基本情况介绍", "${ai:companyProfile}（约100–200字）"),
        ("三、企业进行数字化改造建设前的信息化情况", "${ai:digitalBefore}（约100–200字）"),
        ("四、本次数字化改造建设情况概述", "${ai:digitalBuild}（约100–200字）"),
        ("五、项目运行情况及达到的经济和社会效益", "${ai:benefits}（约100–200字）"),
        ("六、项目建设佐证材料", None),
        ("七、数字化转型蓝图与实施计划", None),
        ("八、数字化成效", "${ai:effectiveness}（2–3行）"),
        ("九、应用场景解决方案", "${ai:scenarios}（2–3行）"),
    ]
    for title, body in sections:
        doc.add_heading(title, 1)
        if title.startswith("六、"):
            for code, text in [
                ("3.1.1 产线设备数字化", "${ai:evidence_3_1_1}"),
                ("3.1.2 产线设备联网化", "${ai:evidence_3_1_2}"),
                ("3.1.3 网络设施及安全", "${ai:evidence_3_1_3}"),
            ]:
                doc.add_heading(code, 2)
                doc.add_paragraph(text)
        elif title.startswith("七、"):
            for i in range(1, 8):
                doc.add_heading(f"3.2.{i}", 2)
                doc.add_paragraph("${ai:plan_3_2_%d}" % i)
        elif body:
            doc.add_paragraph(body)
    doc.add_paragraph("模板版本：declaration-v1 ｜ AI 生成段落以 ${ai:*} 标记，生成后不得残留占位符。")
    save(doc, "declaration/申报书模板-v1.docx")


SAMPLES = [
    dict(
        rel="samples/样例A-初筛调研表-已填写.docx",
        data=dict(
            name="楚天云溪机械制造有限公司",
            address="湖北省襄阳市云溪区工业园区纬三路 18 号（虚构）",
            employees="86 人",
            yearOutput="2000万-5000万",
            industry="装备制造",
            surveyDate="2027-01-12",
            contact="王建国 138xxxx1234",
            digitalBase="有单机版财务软件记账；办公以微信和个人邮箱为主；生产进度靠纸质台账，设备无联网。",
            digitalStage="单点系统（孤岛）",
            willingness="高（主动想做）",
            systems="无系统",
            priority="A 优先跟进",
            conclusion="约深度访谈",
            remark="企业主改造意愿强，希望年内完成进销存上线。",
        ),
    ),
    dict(
        rel="samples/样例B-初筛调研表-已填写.docx",
        data=dict(
            name="金穗食品有限公司",
            address="湖北省荆门市金穗大道 66 号（虚构）",
            employees="132 人",
            yearOutput="5000万-1亿",
            industry="食品加工",
            surveyDate="2027-01-15",
            contact="李文静 139xxxx5678",
            digitalBase="财务使用单机版软件并已运行多年；仓库出入库有简单电子表格；无生产管理系统。",
            digitalStage="单点系统（孤岛）",
            willingness="中（被政策推动）",
            systems="已有财务系统",
            priority="B 适时跟进",
            conclusion="约深度访谈",
            remark="关注补贴申报与成本核算。",
        ),
    ),
    dict(
        rel="samples/样例C-初筛调研表-已填写.docx",
        data=dict(
            name="云梦纺织科技有限公司",
            address="湖北省孝感市云梦县纺织产业园 8 号（虚构）",
            employees="260 人",
            yearOutput="1-5亿",
            industry="纺织服装",
            surveyDate="2027-01-18",
            contact="张立 137xxxx9012",
            digitalBase="ERP 已覆盖采购/销售/财务；部分设备带数据接口但未联网；有手工生产日报。",
            digitalStage="系统集成（打通）",
            willingness="高（主动想做）",
            systems="已有ERP系统",
            priority="B 适时跟进",
            conclusion="约深度访谈",
            remark="拟申报省级数字化转型标杆。",
        ),
    ),
]


def main():
    screening_doc()  # 空白模板
    for s in SAMPLES:
        screening_doc(data=s["data"], out_rel=s["rel"])
    diagnosis_template()
    solution_template("已有ERP系统", "solution/解决方案-已有ERP系统-v1.docx")
    solution_template("已有财务系统", "solution/解决方案-已有财务系统-v1.docx")
    solution_template("无系统", "solution/解决方案-无系统-v1.docx")
    declaration_template()
    print("all docx generated.")


if __name__ == "__main__":
    main()
