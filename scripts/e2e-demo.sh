#!/usr/bin/env bash
# 端到端演示流程验证（H2 + Mock AI）：初筛→深度访谈→解决方案→申报书→看板
set -e
BASE=http://localhost:18080
TS=$(date +%H%M%S)
T=/tmp/sme-e2e
mkdir -p $T

# 等待就绪
for i in $(seq 1 20); do
  R=$(curl -s -m 3 $BASE/healthz 2>/dev/null) && [ -n "$R" ] && break
  sleep 3
done
echo "1) healthz: $R"

# 取 CSRF
curl -s -c $T/cookies $BASE/healthz > /dev/null
CSRF=$(grep XSRF-TOKEN $T/cookies | awk '{print $7}')
H="X-XSRF-TOKEN: $CSRF"

# 登录（项目经理，可建政策项目）
LOGIN=$(curl -s -b $T/cookies -c $T/cookies -H "$H" -H "Content-Type: application/json" \
  -d '{"username":"zhangpm","password":"zhang123"}' $BASE/api/auth/login)
echo "2) login: $LOGIN"

# 建政策项目
POL=$(curl -s -b $T/cookies -H "$H" -H "Content-Type: application/json" \
  -d '{"code":"P-DEMO-$TS","name":"演示数字化转型项目","type":"数转","region":"演示市"}' \
  $BASE/api/policy-projects)
POL_ID=$(echo "$POL" | python -c "import sys,json;print(json.load(sys.stdin)['id'])")
echo "3) policy: $POL (id=$POL_ID)"

# 建企业-项目
EP=$(curl -s -b $T/cookies -H "$H" -H "Content-Type: application/json" \
  -d "{\"enterpriseName\":\"楚天云溪机械制造有限公司\",\"policyProjectId\":$POL_ID}" \
  $BASE/api/enterprise-projects)
EP_ID=$(echo "$EP" | python -c "import sys,json;print(json.load(sys.stdin)['id'])")
echo "4) ep created: $EP (id=$EP_ID)"

# 初筛上传（样例A docx）
SCR=$(curl -s -b $T/cookies -H "$H" -F "file=@../templates/samples/样例A-初筛调研表-已填写.docx" \
  $BASE/api/enterprise-projects/$EP_ID/screening/file)
echo "5) screening upload: $SCR"
TASK1=$(echo "$SCR" | python -c "import sys,json;print(json.load(sys.stdin)['taskId'])")

wait_task() {
  local tid=$1 n=0
  while [ $n -lt 30 ]; do
    S=$(curl -s -b $T/cookies $BASE/api/tasks/$tid)
    ST=$(echo "$S" | python -c "import sys,json;print(json.load(sys.stdin).get('status'))" 2>/dev/null)
    if [ "$ST" = "succeeded" ] || [ "$ST" = "failed" ]; then echo "$S"; return; fi
    sleep 1; n=$((n+1))
  done
  echo "TIMEOUT: $S"
}

echo "6) extract task: $(wait_task $TASK1 | python -c "import sys,json;d=json.load(sys.stdin);print('status=',d['status'],'| fields=',len(d.get('resultJson','{}') and json.loads(d.get('resultJson','{}')).get('fields',{})),'| errors=',len(json.loads(d.get('resultJson','{}')).get('errors',[])))" 2>/dev/null || echo RAW_FAIL)"

# 保存初筛修正（结论=约深度访谈）
FIELDS=$(curl -s -b $T/cookies -H "$H" -H "Content-Type: application/json" -X PATCH \
  -d "{\"name\":\"楚天云溪机械制造有限公司$TS\",\"address\":\"湖北省襄阳市云溪区工业园区纬三路 18 号（虚构）\",\"employees\":\"86 人\",\"yearOutput\":\"2000万-5000万\",\"industry\":\"装备制造\",\"surveyDate\":\"2027-01-12\",\"contact\":\"王建国 138xxxx1234\",\"digitalStage\":\"单点系统（孤岛）\",\"willingness\":\"高（主动想做）\",\"systems\":\"无系统\",\"priority\":\"A 优先跟进\",\"conclusion\":\"约深度访谈\"}" \
  $BASE/api/enterprise-projects/$EP_ID/screening/fields)
echo "7) apply screening: $FIELDS"

STATUS=$(curl -s -b $T/cookies $BASE/api/enterprise-projects/$EP_ID | python -c "import sys,json;print(json.load(sys.stdin)['status'])")
echo "8) status after screening: $STATUS (期望 TO_INTERVIEW)"

# 深度访谈：上传评测表（样例A xlsx）
IV=$(curl -s -b $T/cookies -H "$H" -F "file=@../templates/samples/样例A-评测调研表-已填写.xlsx" \
  $BASE/api/enterprise-projects/$EP_ID/interview/file)
TASK2=$(echo "$IV" | python -c "import sys,json;print(json.load(sys.stdin)['taskId'])")
echo "9) survey parse: $(wait_task $TASK2 | python -c "import sys,json;d=json.load(sys.stdin);r=json.loads(d.get('resultJson') or '{}');print('status=',d['status'],'| totalScore=',r.get('totalScore'),'| level=',r.get('level'))")"

# 生成诊断报告
REP=$(curl -s -b $T/cookies -H "$H" -X POST $BASE/api/enterprise-projects/$EP_ID/interview/report)
TASK3=$(echo "$REP" | python -c "import sys,json;print(json.load(sys.stdin)['taskId'])")
echo "10) report gen: $(wait_task $TASK3 | python -c "import sys,json;d=json.load(sys.stdin);r=json.loads(d.get('resultJson') or '{}');print('status=',d['status'],'| fileId=',r.get('fileId'),'| level=',r.get('level'))")"

STATUS=$(curl -s -b $T/cookies $BASE/api/enterprise-projects/$EP_ID | python -c "import sys,json;print(json.load(sys.stdin)['status'])")
echo "11) status after report: $STATUS (期望 TO_SOLUTION)"

# 解决方案：智能生成（一级 → 放行）
SOL=$(curl -s -b $T/cookies -H "$H" -X POST $BASE/api/enterprise-projects/$EP_ID/solution/generate)
TASK4=$(echo "$SOL" | python -c "import sys,json;print(json.load(sys.stdin)['taskId'])")
echo "12) solution gen: $(wait_task $TASK4 | python -c "import sys,json;d=json.load(sys.stdin);r=json.loads(d.get('resultJson') or '{}');print('status=',d['status'],'| variant=',r.get('variant'))")"

STATUS=$(curl -s -b $T/cookies $BASE/api/enterprise-projects/$EP_ID | python -c "import sys,json;print(json.load(sys.stdin)['status'])")
echo "13) status after solution: $STATUS (期望 TO_DECLARATION)"

# 申报书：信用代码 + 生成
CC=$(curl -s -b $T/cookies -H "$H" -H "Content-Type: application/json" -X PATCH \
  -d '{"creditCode":"91420100MA4DEMO00X"}' $BASE/api/enterprise-projects/$EP_ID/declaration/credit-code)
echo "14) credit code: $CC"
DEC=$(curl -s -b $T/cookies -H "$H" -X POST $BASE/api/enterprise-projects/$EP_ID/declaration/generate)
TASK5=$(echo "$DEC" | python -c "import sys,json;print(json.load(sys.stdin)['taskId'])")
echo "15) declaration gen: $(wait_task $TASK5 | python -c "import sys,json;d=json.load(sys.stdin);r=json.loads(d.get('resultJson') or '{}');print('status=',d['status'],'| fileId=',r.get('fileId'))")"

DETAIL=$(curl -s -b $T/cookies $BASE/api/enterprise-projects/$EP_ID)
echo "16) final status: $(echo "$DETAIL" | python -c "import sys,json;print(json.load(sys.stdin)['status'])") (期望 DECLARED)"
echo "17) creditCode on detail: $(echo "$DETAIL" | python -c "import sys,json;print(json.load(sys.stdin)['enterprise']['creditCode'])")"

# 看板
echo "18) funnel: $(curl -s -b $T/cookies "$BASE/api/dashboard/funnel?type=%E6%95%B0%E8%BD%AC")"

# 网关负例：二级企业应被拒（用样例B 重新解析？此处直接验证 gate 逻辑已由单元测试覆盖）
echo "E2E DONE"
