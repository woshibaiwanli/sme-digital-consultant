# templates/ — 版本化文档模板与演示规则

本目录是**产品资产**：所有 docx/xlsx 模板、评分规则、虚构企业样例都入库并带版本号。改动必须走 PR，并更新本文件与 `manifest.yaml`。

## 生成方式（幂等，可重复运行）

```bash
"$TENCENT_DOCX_PYTHON" scripts/gen_docx.py   # 或 python scripts/gen_docx.py（需 python-docx）
python scripts/gen_xlsx.py                   # 需要 openpyxl + pyyaml
```

- 唯一事实来源：`scoring/rules-v1.yaml`（评分与方案映射）。`scripts/gen_xlsx.py` 解析它生成评测表；Java 评分引擎（M4）解析它重算得分。
- 修改规则/模板：改 `rules-v1.yaml` 或脚本 → 重新生成 → 更新 `manifest.yaml` 版本 → 回归黄金样例（`samples/expected-results.md`）。

## 目录与文件

| 路径 | 说明 | 版本 |
| --- | --- | --- |
| `screening/初筛调研表-v1.docx` | 初筛空白模板（☐/☑ 勾选 + 文本项） | screening-v1 |
| `interview/评测调研表-v1.xlsx` | 评测空白模板（按表头解析，非固定列字母） | rules-v1 |
| `scoring/rules-v1.yaml` | 演示评分规则：4 维度 18 题、等级区间、方案映射 | rules-v1 |
| `diagnosis/诊断报告模板-v1.docx` | 诊断报告：`${var}` 系统字段 + `${ai:*}` 生成段 | diagnosis-v1 |
| `solution/解决方案-{已有ERP系统|已有财务系统|无系统}-v1.docx` | 3 份解决方案，变量仅企业名/诊断日期/总分/等级 | solution-v1 |
| `declaration/申报书模板-v1.docx` | 申报书：系统字段 + 16 个 `${ai:*}` 章节 | declaration-v1 |
| `samples/样例{A|B|C}-初筛调研表-已填写.docx` | 3 家虚构企业的初筛输入 | - |
| `samples/样例{A|B|C}-评测调研表-已填写.xlsx` | 3 家虚构企业的评测输入（含勾选与得分） | - |
| `samples/expected-results.md` | 黄金样例期望值（总分/等级/方案映射） | - |

## 演示样例（虚构）

| 样例 | 企业 | 行业 | 期望总分 | 期望等级 | 现有系统 → 方案映射 |
| --- | --- | --- | --- | --- | --- |
| A | 楚天云溪机械制造有限公司 | 装备制造 | 32 | 一级 | 无系统 → 无系统模板 |
| B | 金穗食品有限公司 | 食品加工 | 49 | 二级 | 已有财务系统 → 已有财务系统模板 |
| C | 云梦纺织科技有限公司 | 纺织服装 | 65 | 三级 | 已有ERP系统 → 已有ERP系统模板（但诊断 ≥二级，智能生成应被拒） |

> 三个样例覆盖了评分区间、等级边界与方案准入的全部关键路径；任何规则/模板改动都要重新核对这张表。
