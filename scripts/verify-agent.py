#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""真实环境验证脚本：知识库 API + 智能体 ReAct（真实大模型 + MySQL）。
用法：python scripts/verify-agent.py [base_url]
"""
import json
import sys
import time
import urllib.request
import urllib.error
import http.cookiejar

BASE = sys.argv[1] if len(sys.argv) > 1 else "http://localhost:18080"

cj = http.cookiejar.CookieJar()
opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(cj))


def csrf():
    for c in cj:
        if c.name == "XSRF-TOKEN":
            return urllib.parse.unquote(c.value)
    return ""


import urllib.parse


def call(method, path, body=None, raw=False):
    url = BASE + path
    data = None
    headers = {}
    if body is not None:
        data = json.dumps(body).encode("utf-8")
        headers["Content-Type"] = "application/json"
    if method != "GET":
        headers["X-XSRF-TOKEN"] = csrf()
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with opener.open(req, timeout=60) as resp:
            b = resp.read()
            if raw:
                return resp.status, b
            return resp.status, json.loads(b) if b else {}
    except urllib.error.HTTPError as e:
        b = e.read()
        try:
            return e.code, json.loads(b)
        except Exception:
            return e.code, {"raw": b.decode("utf-8", "ignore")}


def wait_task(task_id, timeout=180):
    t0 = time.time()
    while time.time() - t0 < timeout:
        st, t = call("GET", f"/api/tasks/{task_id}")
        if st == 200 and t.get("status") in ("succeeded", "failed"):
            return t
        time.sleep(2)
    return {"status": "TIMEOUT"}


def login():
    call("GET", "/healthz", raw=True)
    st, r = call("POST", "/api/auth/login", {"username": "zhangpm", "password": "zhang123"})
    assert st == 200, (st, r)
    print(f"[登录] {r.get('displayName')} / {r.get('role')}")


def verify_kb():
    print("\n========== 一、知识库（MySQL kb_document / kb_chunk） ==========")
    st, docs = call("GET", "/api/kb/documents")
    print(f"[列表] {st} 文档数={len(docs)} → {[d['title'] for d in docs]}")
    assert len(docs) >= 3, "应有 3 篇种子知识文档"

    q = "设备联网率 网络设施 安全"
    st, r = call("GET", "/api/kb/search?q=" + urllib.parse.quote(q) + "&topK=3")
    hits = r.get("hits", [])
    print(f"[检索] q={q!r} 命中={len(hits)}"
          f" top1={hits[0]['title'] if hits else None} score={hits[0]['score'] if hits else None}")
    assert hits, "检索应命中种子文档"
    print("       snippet:", hits[0]["snippet"][:70].replace("\n", " "))

    # 新增 → 检索 → 删除（真实入库/删除）
    st, r = call("POST", "/api/kb/documents", {
        "title": "临时验证文档-" + str(int(time.time())),
        "category": "验证",
        "content": "企业申请数字化改造补贴需提交设备清单与发票扫描件，并提供上年度产值证明。"
    })
    doc_id = r["id"]
    print(f"[入库] id={doc_id} chunkCount={r['chunkCount']}")
    st, r = call("GET", "/api/kb/search?q=" + urllib.parse.quote("补贴 设备清单 发票") + "&topK=3")
    found = any(h["documentId"] == doc_id for h in r.get("hits", []))
    print(f"[检索新文档] 命中={found} top1={r['hits'][0]['title'] if r.get('hits') else None}")
    assert found, "新入库文档应可被检索"
    st, r = call("DELETE", f"/api/kb/documents/{doc_id}")
    st, r = call("GET", "/api/kb/search?q=" + urllib.parse.quote("补贴 设备清单 发票") + "&topK=5")
    still = any(h["documentId"] == doc_id for h in r.get("hits", []))
    print(f"[删除] ok={not still}")
    assert not still, "删除后不应再被检索"
    st, r = call("GET", "/api/kb/documents")
    print(f"[删除后列表] 文档数={len(r)}")


def ask(conv_id, question, label):
    print(f"\n---- 提问[{label}]：{question}")
    st, r = call("POST", f"/api/ai/conversations/{conv_id}/messages", {"content": question})
    assert st == 200, (st, r)
    task_id = r.get("taskId")
    print(f"  taskId={task_id} agentRunId={r.get('agentRunId')}")
    t = wait_task(task_id)
    print(f"  任务状态={t.get('status')} 耗时约见下")
    assert t.get("status") == "succeeded", t
    st, run = call("GET", f"/api/agent/runs/by-task/{task_id}")
    assert st == 200, (st, run)
    rr = run["run"]
    print(f"  run: status={rr['status']} model={rr['modelId']} steps={rr['stepsCount']}")
    for s in run["steps"]:
        tpe = s["type"]
        if tpe == "THOUGHT":
            print(f"    [{s['seq']}] THOUGHT: {(s.get('thought') or '')[:80]}")
        elif tpe == "ACTION":
            print(f"    [{s['seq']}] ACTION : {s['toolName']} {s.get('toolArgs')}")
        elif tpe == "OBSERVATION":
            print(f"    [{s['seq']}] OBSERVE: success={s['success']} latencyMs={s.get('latencyMs')}"
                  f" obs={(s.get('observation') or '')[:110].replace(chr(10), ' ')}")
        elif tpe == "FINAL":
            print(f"    [{s['seq']}] FINAL  : {(s.get('observation') or '')[:120].replace(chr(10), ' ')}")
        else:
            print(f"    [{s['seq']}] {tpe}: {(s.get('observation') or '')[:100]}")
    st, msgs = call("GET", f"/api/ai/conversations/{conv_id}/messages")
    last = [m for m in msgs if m["role"] == "ASSISTANT"][-1]
    print("  助手回答:", (last.get("content") or "")[:200].replace("\n", " "))
    return run


def verify_agent():
    print("\n========== 二、ReAct 智能体（真实大模型 + MySQL） ==========")
    st, tools = call("GET", "/api/agent/tools")
    print(f"[工具清单] {[t['name'] for t in tools]}")
    assert {t["name"] for t in tools} >= {"kb_search", "enterprise_lookup", "funnel_stats"}

    st, c = call("POST", "/api/ai/conversations", {})
    conv_id = c["id"]
    print(f"[会话] id={conv_id}")

    r1 = ask(conv_id, "知识库里对设备联网改造有什么要求？", "知识库检索")
    tools_used = [s["toolName"] for s in r1["steps"] if s["type"] == "ACTION"]
    print("  → 使用工具:", tools_used)
    assert "kb_search" in tools_used, "应调用 kb_search"

    r2 = ask(conv_id, "查一下楚天云溪机械制造有限公司现在的进度和诊断等级", "企业查询")
    tools_used = [s["toolName"] for s in r2["steps"] if s["type"] == "ACTION"]
    print("  → 使用工具:", tools_used)
    assert "enterprise_lookup" in tools_used, "应调用 enterprise_lookup"

    r3 = ask(conv_id, "帮我统计 2027 年 1 月 1 日到 2027 年 12 月 31 日的业务漏斗和等级分布数据", "看板统计")
    tools_used = [s["toolName"] for s in r3["steps"] if s["type"] == "ACTION"]
    print("  → 使用工具:", tools_used)
    assert "funnel_stats" in tools_used, "应调用 funnel_stats"

    # 记忆验证：同一会话追问指代
    r4 = ask(conv_id, "刚才查的那家企业，下一步应该做什么？", "会话记忆")
    print("  → 使用工具:", [s["toolName"] for s in r4["steps"] if s["type"] == "ACTION"])
    print("\n√ 智能体验证通过")


if __name__ == "__main__":
    login()
    verify_kb()
    verify_agent()
    print("\nALL VERIFICATIONS PASSED")
