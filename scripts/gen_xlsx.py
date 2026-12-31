#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""生成评测调研表模板与 3 家虚构企业的已填写样例（M0-04）。

数据来源：templates/scoring/rules-v1.yaml（唯一事实来源）。
运行方式：python scripts/gen_xlsx.py   （需要 openpyxl、pyyaml）

自检：样例 A/B/C 的总分与等级必须等于 expected-results.md 中的期望值，
否则脚本以非 0 退出。
"""
import os

import openpyxl
import yaml

BASE = os.path.normpath(os.path.join(os.path.dirname(__file__), "..", "templates"))
RULES_PATH = os.path.join(BASE, "scoring", "rules-v1.yaml")
HEADERS = ["指标编号", "一级指标", "题目", "选项", "选项分值", "勾选(√)", "得分"]
CHECK = "√"

with open(RULES_PATH, encoding="utf-8") as f:
    RULES = yaml.safe_load(f)

LEVELS = {lv["name"]: (lv["min"], lv["max"]) for lv in RULES["levels"]}


def level_of(total: int) -> str:
    for name, (low, high) in LEVELS.items():
        if low <= total <= high:
            return name
    raise ValueError(f"总分 {total} 不在任何等级区间: {LEVELS}")


def build_sheet(ws, chosen=None, meta=None):
    """chosen: {题目code: 选项label}；meta: 企业名称/调研日期/系统/填表人。"""
    chosen = chosen or {}
    meta = meta or {}
    ws.merge_cells("A1:G1")
    ws["A1"] = "中小企业数字化水平评测调研表（演示版 %s）" % RULES["version"]
    ws["A2"] = "总分"
    ws["B2"] = meta.get("total", "")
    ws["C2"] = "等级"
    ws["D2"] = meta.get("level", "")
    ws["E2"] = "规则版本"
    ws["F2"] = RULES["version"]
    for col, h in enumerate(HEADERS, start=1):
        ws.cell(row=4, column=col, value=h)
    row = 5
    total = 0
    for dim in RULES["dimensions"]:
        for q in dim["questions"]:
            for opt in q["options"]:
                checked = chosen.get(q["code"]) == opt["label"]
                ws.cell(row=row, column=1, value=q["code"])
                ws.cell(row=row, column=2, value=dim["name"])
                ws.cell(row=row, column=3, value=q["topic"])
                ws.cell(row=row, column=4, value=opt["label"])
                ws.cell(row=row, column=5, value=opt["score"])
                ws.cell(row=row, column=6, value=CHECK if checked else "")
                score = opt["score"] if checked else ""
                ws.cell(row=row, column=7, value=score)
                if checked:
                    total += opt["score"]
                row += 1
    if chosen:
        ws["B2"] = total
        ws["D2"] = level_of(total)
    ws.column_dimensions["A"].width = 9
    ws.column_dimensions["B"].width = 16
    ws.column_dimensions["C"].width = 26
    ws.column_dimensions["D"].width = 14
    ws.column_dimensions["E"].width = 9
    ws.column_dimensions["F"].width = 9
    ws.column_dimensions["G"].width = 9
    return total


def build_extra(ws, meta):
    ws.merge_cells("A1:B1")
    ws["A1"] = "补充信息"
    rows = [
        ("企业名称", meta.get("name", "")),
        ("调研日期", meta.get("surveyDate", "")),
        ("填表人", meta.get("filler", "")),
    ]
    for i, (k, v) in enumerate(rows, start=2):
        ws.cell(row=i, column=1, value=k)
        ws.cell(row=i, column=2, value=v)
    ws.cell(row=5, column=1, value="现有数字化系统（勾选）")
    keys = {c["key"]: c["label"] for c in RULES["solution"]["checkboxes"]}
    for i, (key, label) in enumerate(keys.items(), start=6):
        mark = CHECK if meta.get("systems") == label else ""
        ws.cell(row=i, column=1, value=label)
        ws.cell(row=i, column=2, value=mark)
    ws.cell(row=10, column=1, value="其他：")
    ws.cell(row=10, column=2, value="")
    ws.column_dimensions["A"].width = 24
    ws.column_dimensions["B"].width = 28


def save(wb, rel):
    path = os.path.join(BASE, rel)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    wb.save(path)
    print("saved:", os.path.relpath(path, os.path.join(BASE, "..")))


def new_workbook():
    wb = openpyxl.Workbook()
    ws = wb.active
    ws.title = "评测表"
    extra = wb.create_sheet("补充信息")
    return wb, ws, extra


def main():
    # 1) 空白模板
    wb, ws, extra = new_workbook()
    build_sheet(ws)
    build_extra(extra, {})
    save(wb, "interview/评测调研表-v1.xlsx")

    # 2) 三家虚构企业样例（选择项与期望总分/等级见 samples/expected-results.md）
    samples = [
        dict(rel="samples/样例A-评测调研表-已填写.xlsx",
             name="楚天云溪机械制造有限公司", surveyDate="2027-01-12", filler="王建国",
             systems="无系统",
             chosen={"D1-1": "部分覆盖", "D1-2": "30%-60%", "D1-3": "部分具备", "D1-4": "兼职",
                     "D2-1": "单点使用", "D2-2": "部分使用", "D2-3": "部分覆盖", "D2-4": "简单台账", "D2-5": "初步尝试",
                     "D3-1": "20%-50%", "D3-2": "单点使用", "D3-3": "单点系统", "D3-4": "纸质记录", "D3-5": "无",
                     "D4-1": "孤岛", "D4-2": "无", "D4-3": "无", "D4-4": "支撑决策"},
             expect=(32, "一级")),
        dict(rel="samples/样例B-评测调研表-已填写.xlsx",
             name="金穗食品有限公司", surveyDate="2027-01-15", filler="李文静",
             systems="已有财务系统",
             chosen={"D1-1": "全覆盖", "D1-2": "30%-60%", "D1-3": "部分具备", "D1-4": "兼职",
                     "D2-1": "单点使用", "D2-2": "全面使用", "D2-3": "部分覆盖", "D2-4": "简单台账", "D2-5": "成熟运营",
                     "D3-1": "20%-50%", "D3-2": "单点使用", "D3-3": "与生产打通", "D3-4": "单点记录", "D3-5": "无",
                     "D4-1": "部分集成", "D4-2": "手工备份", "D4-3": "无", "D4-4": "简单统计"},
             expect=(49, "二级")),
        dict(rel="samples/样例C-评测调研表-已填写.xlsx",
             name="云梦纺织科技有限公司", surveyDate="2027-01-18", filler="张立",
             systems="已有ERP系统",
             chosen={"D1-1": "全覆盖", "D1-2": "30%-60%", "D1-3": "完备", "D1-4": "兼职",
                     "D2-1": "与业务打通", "D2-2": "全面使用", "D2-3": "全流程", "D2-4": "简单台账", "D2-5": "成熟运营",
                     "D3-1": "高于50%", "D3-2": "与设备联动", "D3-3": "单点系统", "D3-4": "全过程追溯", "D3-5": "手工报表",
                     "D4-1": "孤岛", "D4-2": "无", "D4-3": "基础防护", "D4-4": "无"},
             expect=(65, "三级")),
    ]
    failed = []
    for s in samples:
        wb, ws, extra = new_workbook()
        total = build_sheet(ws, chosen=s["chosen"])
        level = level_of(total)
        build_sheet(ws, chosen=s["chosen"], meta=dict(total=total, level=level))
        build_extra(extra, dict(name=s["name"], surveyDate=s["surveyDate"],
                                filler=s["filler"], systems=s["systems"]))
        ok = (total, level) == s["expect"]
        print(f"{s['name']}: total={total} level={level} expect={s['expect']} -> {'OK' if ok else 'FAIL'}")
        if not ok:
            failed.append(s["name"])
        save(wb, s["rel"])
    if failed:
        raise SystemExit("样例与期望不一致: %s" % failed)
    print("all xlsx generated; golden check passed.")


if __name__ == "__main__":
    main()
