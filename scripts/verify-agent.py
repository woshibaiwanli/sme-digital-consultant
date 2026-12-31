#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""
统一 Agent 入口的真实环境验证脚本（HTTP，真实大模型 + MySQL）。

覆盖：
  1) 统一接口与工具清单（24 项能力）
  2) 知识库问答（kb_search）
  3) 看板统计（dashboard_stats）
  4) 完整业务对话闭环：创建政策项目 → 创建企业项目 → 上传初筛调研表并识别 → 确认初筛结论
     → 上传评测调研表评分（32 分一级）→ 生成诊断报告 → 生成解决方案 → 设置信用代码 → 生成申报书
     → 查询进度与文件 → 报告总结改写（生成可下载产物）
  5) 语音转文字（上传 wav → audio_transcribe）

用法：
  python scripts/verify-agent.py [base_url]            # 默认 http://localhost:18080
  python scripts/verify-agent.py http://localhost:18080 --quick   # 仅 1-3 步

前置：后端已以真实模型启动（bash scripts/dev.sh mysql），数据库为 MySQL。
脚本会在库中创建带时间戳的测试数据（政策项目、企业项目、会话等），不会删除已有数据。
"""
import http.cookiejar
import json
import os
import struct
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
import wave

BASE = "http://localhost:18080"
QUICK = False
for arg in sys.argv[1:]:
    if arg == "--quick":
        QUICK = True
    elif arg.startswith("http"):
        BASE = arg.rstrip("/")

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SAMPLES = os.path.join(ROOT, "templates", "samples")

cj = http.cookiejar.CookieJar()
opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(cj))

PASS = 0
FAIL = 0


def csrf():
    for c in cj:
        if c.name == "XSRF-TOKEN":
            return urllib.parse.unquote(c.value)
    return ""


def http(method, path, body=None, raw_body=None, content_type=None, timeout=180):
    headers = {"X-XSRF-TOKEN": csrf()}
    data = None
    if raw_body is not None:
        data = raw_body
        headers["Content-Type"] = content_type
    elif body is not None:
        data = json.dumps(body).encode("utf-8")
        headers["Content-Type"] = "application/json"
    req = urllib.request.Request(BASE + path, data=data, headers=headers, method=method)
    try:
        with opener.open(req, timeout=timeout) as resp:
            raw = resp.read()
            return json.loads(raw.decode("utf-8")) if raw else {}
    except urllib.error.HTTPError as e:
        detail = e.read().decode("utf-8", "ignore")
        raise RuntimeError(f"HTTP {e.code} {method} {path}: {detail[:500]}")


def upload(conv_id, filename, path=None, content_bytes=None, mime="application/octet-stream"):
    boundary = "----smeVerify" + uuid.uuid4().hex
    if content_bytes is None:
        with open(path, "rb") as f:
            content_bytes = f.read()
    parts = []
    parts.append(("--" + boundary + "\r\n").encode())
    parts.append((
        f'Content-Disposition: form-data; name="file"; filename="{filename}"\r\n'
        f"Content-Type: {mime}\r\n\r\n"
    ).encode("utf-8"))
    parts.append(content_bytes)
    parts.append(("\r\n--" + boundary + "--\r\n").encode())
    raw = b"".join(parts)
    return http("POST", f"/api/agent/conversations/{conv_id}/attachments", raw_body=raw,
                content_type="multipart/form-data; boundary=" + boundary)


def tool_actions(trace):
    """返回 (toolName, success) 列表（来自 ACTION + 对应 OBSERVATION）。"""
    steps = trace.get("steps", [])
    out = []
    for i, s in enumerate(steps):
        if s.get("type") == "ACTION":
            ok = None
            for nxt in steps[i + 1:]:
                if nxt.get("type") == "OBSERVATION":
                    ok = nxt.get("success")
                    break
            out.append((s.get("toolName"), ok))
    return out


def tool_used(trace, name):
    return any(t == name and ok is True for t, ok in tool_actions(trace))


def wait_run(task_id, timeout=240):
    deadline = time.time() + timeout
    last = None
    while time.time() < deadline:
        try:
            tr = http("GET", f"/api/agent/runs/by-task/{task_id}")
        except RuntimeError:
            time.sleep(1.5)
            continue
        last = tr
        status = (tr.get("run") or {}).get("status")
        if status in ("SUCCEEDED", "FAILED", "MAX_STEPS"):
            return tr
        time.sleep(2)
    raise RuntimeError(f"智能体运行超时（task {task_id}）：{json.dumps(last, ensure_ascii=False)[:300]}")


def wait_business_tasks(conv_id, run_id, timeout=240):
    """等本次运行提交的后台任务全部结束（pending/running → 终态）。"""
    deadline = time.time() + timeout
    last = []
    while time.time() < deadline:
        msgs = http("GET", f"/api/agent/conversations/{conv_id}/messages")
        tasks = []
        for m in msgs:
            run = m.get("run") or {}
            if run.get("runId") == run_id:
                tasks = run.get("tasks") or []
        last = tasks
        if tasks and all(t.get("status") not in ("pending", "running") for t in tasks):
            return tasks
        time.sleep(2.5)
    return last


def send_and_wait(conv_id, text, expect_tools=(), wait_tasks=False, timeout=240):
    r = http("POST", f"/api/agent/conversations/{conv_id}/messages", {"content": text})
    tr = wait_run(r["taskId"], timeout=timeout)
    run = tr.get("run") or {}
    actions = tool_actions(tr)
    labels = [t + ("(ok)" if ok else "(err)") for t, ok in actions]
    print(f"  · run {run.get('id')} status={run.get('status')} steps={len(tr.get('steps', []))} tools={labels}")
    answer = (run.get("answer") or "").replace("\n", " ").strip()
    print(f"    answer: {answer[:220]}{'…' if len(answer) > 220 else ''}")
    if run.get("status") != "SUCCEEDED":
        raise RuntimeError(f"运行未成功：{run.get('status')} {run.get('errorCode')} {run.get('errorMsg')}")
    for tool in expect_tools:
        if not tool_used(tr, tool):
            raise RuntimeError(f"期望调用工具 {tool}（成功），实际：{actions}；回答：{answer[:200]}")
    tasks = []
    if wait_tasks:
        tasks = wait_business_tasks(conv_id, run.get("id"))
        print(f"    后台任务: {[(t.get('taskType'), t.get('status'), (t.get('result') or {}).get('fileId')) for t in tasks]}")
        for t in tasks:
            if t.get("status") != "succeeded":
                raise RuntimeError(f"后台任务未成功：{t.get('taskType')} {t.get('status')} {t.get('errorMsg')}")
    return run, tr, tasks


def check(condition, message):
    global PASS, FAIL
    if condition:
        PASS += 1
        print(f"[PASS] {message}")
    else:
        FAIL += 1
        print(f"[FAIL] {message}")


def make_wav():
    tmp = os.path.join(tempfile.gettempdir(), "sme-verify-tone.wav")
    with wave.open(tmp, "w") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(16000)
        for i in range(8000):
            import math
            w.writeframes(struct.pack("<h", int(2000 * math.sin(2 * math.pi * 440 * i / 16000))))
    return tmp


def main():
    print(f"=== 验证目标：{BASE} ===")
    opener.open(BASE + "/healthz").read()
    print("登录：", http("POST", "/api/auth/login", {"username": "zhangpm", "password": "zhang123"}).get("displayName"))

    # ---------- 1) 工具清单 ----------
    tools = http("GET", "/api/agent/tools")
    names = {t["name"] for t in tools}
    essential = {"kb_search", "kb_add", "kb_delete", "policy_list", "policy_create", "enterprise_lookup",
                 "enterprise_detail", "enterprise_create", "screening_upload", "screening_apply",
                 "interview_score", "report_generate", "solution_generate", "solution_upload",
                 "declaration_set_credit", "declaration_generate", "declaration_upload", "file_delete",
                 "task_manage", "dashboard_stats", "report_optimize", "audio_transcribe", "user_list"}
    check(len(tools) == 24 and essential <= names, f"工具清单：24 项业务能力已注册（实际 {len(tools)} 项）")

    # ---------- 2) 知识库问答 ----------
    print("\n[2] 知识库问答（kb_search）")
    conv_kb = http("POST", "/api/agent/conversations", {})["id"]
    run, tr, _ = send_and_wait(conv_kb, "知识库里关于设备联网改造有哪些要求？", expect_tools=["kb_search"])
    check("设备联网" in (run.get("answer") or ""), "回答引用了知识库内容（设备联网改造要求）")

    # ---------- 3) 看板统计 ----------
    print("\n[3] 数据看板（dashboard_stats）")
    run, tr, _ = send_and_wait(conv_kb, "看看今年数转项目的漏斗和等级分布", expect_tools=["dashboard_stats"])
    check(("漏斗" in (run.get("answer") or "")) or ("初筛" in (run.get("answer") or "")), "回答包含漏斗统计数据")

    if QUICK:
        return finish()

    # ---------- 4) 完整业务闭环 ----------
    ts = time.strftime("%m%d%H%M%S")
    ent_name = f"端到端验证科技有限公司{ts}"
    policy_code = f"P-E2E-{ts}"
    policy_name = f"2027年数转专项{ts}"
    print(f"\n[4] 完整业务闭环（企业：{ent_name}）")
    conv = http("POST", "/api/agent/conversations", {})["id"]

    print(" 4.1 创建政策项目 + 企业项目")
    run, tr, _ = send_and_wait(
        conv,
        f"帮我创建政策项目：编号 {policy_code}，名称 {policy_name}，区域随州市；"
        f"然后为「{ent_name}」创建企业项目并关联这个政策项目。",
        expect_tools=["policy_create", "enterprise_create"])

    print(" 4.2 上传初筛调研表并识别")
    upload(conv, "样例A-初筛调研表-已填写.docx", path=os.path.join(SAMPLES, "样例A-初筛调研表-已填写.docx"))
    run, tr, _ = send_and_wait(
        conv,
        f"把刚上传的初筛调研表挂到「{ent_name}」的企业项目上，提交识别。",
        expect_tools=["screening_upload"], wait_tasks=True)

    print(" 4.3 确认保存初筛信息")
    run, tr, _ = send_and_wait(
        conv,
        "识别完成了，请确认保存初筛信息：初筛结论为约深度访谈，其他字段沿用识别结果。",
        expect_tools=["screening_apply"])

    print(" 4.4 上传评测调研表并评分（期望 32 分 / 一级）")
    upload(conv, "样例A-评测调研表-已填写.xlsx", path=os.path.join(SAMPLES, "样例A-评测调研表-已填写.xlsx"))
    run, tr, _ = send_and_wait(
        conv,
        f"用刚上传的评测调研表给「{ent_name}」评分。",
        expect_tools=["interview_score"])
    ans = run.get("answer") or ""
    check(("32" in ans) and ("一级" in ans), "评测评分结果正确（32 分 / 一级）")

    print(" 4.5 生成诊断报告")
    run, tr, _ = send_and_wait(
        conv,
        f"请为「{ent_name}」生成诊断报告。",
        expect_tools=["report_generate"], wait_tasks=True)

    print(" 4.6 生成解决方案")
    run, tr, _ = send_and_wait(
        conv,
        f"诊断报告已生成，请继续为「{ent_name}」生成解决方案。",
        expect_tools=["solution_generate"], wait_tasks=True)

    print(" 4.7 设置统一社会信用代码")
    run, tr, _ = send_and_wait(
        conv,
        f"请设置「{ent_name}」的统一社会信用代码为 91420100MA4E2E00X。",
        expect_tools=["declaration_set_credit"])

    print(" 4.8 生成申报书")
    run, tr, _ = send_and_wait(
        conv,
        f"现在为「{ent_name}」生成申报书。",
        expect_tools=["declaration_generate"], wait_tasks=True)

    print(" 4.9 查询进度与文件")
    run, tr, _ = send_and_wait(
        conv,
        f"查看「{ent_name}」当前的进度、诊断等级和已有文件清单。",
        expect_tools=["enterprise_detail"])
    ans = run.get("answer") or ""
    check("已出申报书" in ans, "进度正确推进到「已出申报书」")
    check("一级" in ans, "详情中诊断等级为一级")

    print(" 4.10 报告总结改写（生成可下载产物）")
    run, tr, _ = send_and_wait(
        conv,
        f"把「{ent_name}」的诊断报告总结成一段话，生成一个新的文件给我。",
        expect_tools=["report_optimize"])
    artifacts = tr.get("artifacts") or []
    check(len(artifacts) >= 1, f"报告改写产物已生成（{len(artifacts)} 个）")

    # ---------- 5) 语音转文字 ----------
    print("\n[5] 语音转文字（audio_transcribe）")
    conv_audio = http("POST", "/api/agent/conversations", {})["id"]
    wav_path = make_wav()
    upload(conv_audio, "访谈录音.wav", path=wav_path, mime="audio/wav")
    run, tr, _ = send_and_wait(conv_audio, "帮我把这段录音转成文字。", expect_tools=["audio_transcribe"])
    check("text" in tr.get("steps", [])[-1].get("observation", "") or "转写" in (run.get("answer") or "")
          or len(run.get("answer") or "") > 5, "语音转写已返回文本")

    print(f"\n=== 验证结果：PASS={PASS} FAIL={FAIL} ===")
    return finish()


def finish():
    global FAIL
    if FAIL > 0:
        sys.exit(1)


if __name__ == "__main__":
    main()
