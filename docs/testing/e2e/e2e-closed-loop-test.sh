#!/usr/bin/env bash
# MagicOps E2E 闭环测试脚本
# 验证：创建脚本 → 调试 → 提交 → 自审自批拒绝（切片 31）→ 审批 → 签名 → 推送（共享密钥认证，切片 32）→ Runtime 验签加载
#       → Console 发布审计（切片 39）→ 发布历史落库（publish_packages）→ 执行 → 审计 → 下线（切片 38/39）→ 下线后拒绝执行
#
# 前置条件：
#   1. mvn install -DskipTests 已完成
#   2. Java 21 可用
#
# 用法：
#   bash docs/testing/e2e/e2e-closed-loop-test.sh

set -euo pipefail

CONSOLE_PORT=8080
RUNTIME_PORT=8081
CONSOLE_URL="http://localhost:$CONSOLE_PORT"
RUNTIME_URL="http://localhost:$RUNTIME_PORT"
AUTH="admin:magicops-admin"
APPR_AUTH="approver:appr123"
PASS_COUNT=0
FAIL_COUNT=0

# 颜色
GREEN='\033[0;32m'
RED='\033[0;31m'
YELLOW='\033[1;33m'
NC='\033[0m'

pass() { echo -e "${GREEN}✅ PASS${NC}: $1"; PASS_COUNT=$((PASS_COUNT + 1)); }
fail() { echo -e "${RED}❌ FAIL${NC}: $1"; FAIL_COUNT=$((FAIL_COUNT + 1)); }
step() { echo -e "\n${YELLOW}====== $1 ======${NC}"; }

# 统计 Console 审计第一页里、操作人为 admin 的指定事件条数（切片 39）
audit_count() {
    echo "$1" | python3 -c "
import sys, json
items = json.load(sys.stdin)['content']
print(sum(1 for a in items if a['eventType'] == '$2' and a.get('operator') == 'admin'))" 2>/dev/null || echo 0
}

# 统计 Console 侧下线审计（details.stage=console 且原因为指定值）的条数
deactivate_audit_count() {
    echo "$1" | python3 -c "
import sys, json
items = json.load(sys.stdin)['content']
count = 0
for a in items:
    if a['eventType'] != 'PACKAGE_DEACTIVATED' or a.get('operator') != 'admin':
        continue
    details = a.get('details')
    try:
        details = json.loads(details) if isinstance(details, str) else (details or {})
    except ValueError:
        details = {}
    if details.get('stage') == 'console' and details.get('reason') == 'E2E 下线验证':
        count += 1
print(count)" 2>/dev/null || echo 0
}

cleanup() {
    echo ""
    echo "Cleaning up..."
    kill $CONSOLE_PID $RUNTIME_PID 2>/dev/null || true
    wait $CONSOLE_PID $RUNTIME_PID 2>/dev/null || true
    echo "Apps stopped."
}
trap cleanup EXIT

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/../../.." && pwd)"

# 1. 生成共享密钥对
step "生成共享 RSA 密钥对"
eval "$(java -cp "$PROJECT_ROOT/magicops-sign/target/classes" top.cywu.magicops.sign.key.KeyPairGeneratorUtil)"
export MAGICOPS_ENVIRONMENT="development"
export MAGICOPS_RUNTIME_SHARED_SECRET="e2e-push-secret-$RANDOM$RANDOM"
echo "Key ID: $MAGICOPS_KEY_ID"
echo "Push secret configured (Console 与 Runtime 共用)"

# 2. 启动 Console 和 Runtime
step "启动 Console ($CONSOLE_PORT) 和 Runtime ($RUNTIME_PORT)"
java -jar "$PROJECT_ROOT/magicops-console/target/magicops-console-0.1.0-SNAPSHOT.jar" > /tmp/console.log 2>&1 &
CONSOLE_PID=$!
java -jar "$PROJECT_ROOT/magicops-runtime/target/magicops-runtime-0.1.0-SNAPSHOT.jar" > /tmp/runtime.log 2>&1 &
RUNTIME_PID=$!
echo "Console PID: $CONSOLE_PID, Runtime PID: $RUNTIME_PID"

# 等待启动
echo "Waiting for apps to start..."
for i in $(seq 1 30); do
    if curl -s -o /dev/null -u $AUTH "$CONSOLE_URL/api/scripts" 2>/dev/null && \
       curl -s -o /dev/null "$RUNTIME_URL/api/packages/active" 2>/dev/null; then
        echo "Both apps started successfully."
        sleep 2  # Extra time for full initialization
        break
    fi
    sleep 1
done

# 3. E2E 闭环

step "Step 1: 创建脚本 (DRAFT)"
CREATE_RESP=$(curl -s -u $AUTH -X POST "$CONSOLE_URL/api/scripts" \
  -H "Content-Type: application/json" \
  -d '{"name":"e2e-patient-query","projectCode":"hospital-a","scriptType":"DYNAMIC_QUERY"}')
SCRIPT_ID=$(echo "$CREATE_RESP" | python3 -c "import sys,json; print(json.load(sys.stdin)['id'])")
SCRIPT_STATUS=$(echo "$CREATE_RESP" | python3 -c "import sys,json; print(json.load(sys.stdin)['status'])")
if [ "$SCRIPT_STATUS" = "DRAFT" ]; then pass "Script created: id=$SCRIPT_ID, status=DRAFT"; else fail "Expected DRAFT, got $SCRIPT_STATUS"; fi

step "Step 2: 更新草稿 (调试)"
HTTP_CODE=$(curl -s -o /dev/null -w "%{http_code}" -u $AUTH -X PUT "$CONSOLE_URL/api/scripts/$SCRIPT_ID/draft" \
  -H "Content-Type: application/json" \
  -d '{"content":"SELECT 1 AS test_value","routePath":"/api/patients/query","routeMethod":"GET"}')
if [ "$HTTP_CODE" = "200" ]; then pass "Draft updated"; else fail "Draft update failed: HTTP $HTTP_CODE"; fi

step "Step 3: 创建版本"
HTTP_CODE=$(curl -s -o /dev/null -w "%{http_code}" -u $AUTH -X POST "$CONSOLE_URL/api/scripts/$SCRIPT_ID/versions" \
  -H "Content-Type: application/json" \
  -d '{"version":"1.0.0","riskLevel":"LOW"}')
if [ "$HTTP_CODE" = "201" ]; then pass "Version created: v1.0.0"; else fail "Version creation failed: HTTP $HTTP_CODE"; fi

step "Step 4: 提交审批 (admin)"
HTTP_CODE=$(curl -s -o /dev/null -w "%{http_code}" -u $AUTH -X POST "$CONSOLE_URL/api/scripts/$SCRIPT_ID/submit")
if [ "$HTTP_CODE" = "200" ]; then pass "Submitted for approval by admin"; else fail "Submit failed: HTTP $HTTP_CODE"; fi

step "Step 5a: 自审自批被拒绝 (切片 31 分离规则)"
HTTP_CODE=$(curl -s -o /dev/null -w "%{http_code}" -u $AUTH -X POST "$CONSOLE_URL/api/scripts/$SCRIPT_ID/approve" \
  -H "Content-Type: application/json" \
  -d '{"decision":"APPROVED","comment":"self approve attempt"}')
if [ "$HTTP_CODE" = "403" ]; then pass "Self-approval rejected: HTTP 403"; else fail "Self-approval should be rejected, got HTTP $HTTP_CODE"; fi

step "Step 5b: 审批通过 (approver, APPROVED)"
APPROVE_RESP=$(curl -s -u $APPR_AUTH -X POST "$CONSOLE_URL/api/scripts/$SCRIPT_ID/approve" \
  -H "Content-Type: application/json" \
  -d '{"decision":"APPROVED","comment":"E2E test approved"}')
DECISION=$(echo "$APPROVE_RESP" | python3 -c "import sys,json; print(json.load(sys.stdin)['decision'])")
if [ "$DECISION" = "APPROVED" ]; then pass "Approved by approver"; else fail "Approval failed: $DECISION"; fi

# 验证脚本状态
STATUS=$(curl -s -u $AUTH "$CONSOLE_URL/api/scripts/$SCRIPT_ID" | python3 -c "import sys,json; print(json.load(sys.stdin)['status'])")
if [ "$STATUS" = "APPROVED" ]; then pass "Script status: APPROVED"; else fail "Expected APPROVED, got $STATUS"; fi

step "Step 5c: 未携带共享密钥的推送被拒绝 (切片 32, 401)"
HTTP_CODE=$(curl -s -o /dev/null -w "%{http_code}" -X POST "$RUNTIME_URL/api/packages" \
  -H "Content-Type: application/json" \
  -d '{"manifest":{}}')
if [ "$HTTP_CODE" = "401" ]; then pass "Unauthenticated push rejected: HTTP 401"; else fail "Expected 401 for push without secret, got HTTP $HTTP_CODE"; fi

step "Step 6+7: 构建签名 + 推送发布包到 Runtime (携带共享密钥)"
PUBLISH_RESP=$(curl -s -u $AUTH -X POST "$CONSOLE_URL/api/scripts/publish" \
  -H "Content-Type: application/json" \
  -d "{\"scriptIds\":[$SCRIPT_ID],\"environment\":\"development\"}")
PUB_STATUS=$(echo "$PUBLISH_RESP" | python3 -c "import sys,json; print(json.load(sys.stdin)['status'])")
if [ "$PUB_STATUS" = "published" ]; then pass "Package built, signed, and pushed"; else fail "Publish failed: $PUB_STATUS"; fi

step "Step 8: Runtime 验签加载"
ACTIVE_RESP=$(curl -s "$RUNTIME_URL/api/packages/active")
ACTIVE_STATUS=$(echo "$ACTIVE_RESP" | python3 -c "import sys,json; print(json.load(sys.stdin)['status'])")
ACTIVE_VERSION=$(echo "$ACTIVE_RESP" | python3 -c "import sys,json; print(json.load(sys.stdin)['version'])")
if [ "$ACTIVE_STATUS" = "active" ]; then pass "Runtime loaded package: v$ACTIVE_VERSION"; else fail "Package not active: $ACTIVE_STATUS"; fi

step "Step 8b: Console 侧写入签名与推送审计 (切片 39)"
AUDIT_RESP=$(curl -s -u $AUTH "$CONSOLE_URL/api/audit?page=0&size=50")
SIGNED_CNT=$(audit_count "$AUDIT_RESP" PACKAGE_SIGNED)
PUSHED_CNT=$(audit_count "$AUDIT_RESP" PACKAGE_PUSHED)
if [ "$SIGNED_CNT" -ge 1 ] && [ "$PUSHED_CNT" -ge 1 ]; then pass "Console audit has PACKAGE_SIGNED + PACKAGE_PUSHED (operator=admin)"; else fail "Console audit missing publish events: signed=$SIGNED_CNT pushed=$PUSHED_CNT"; fi

step "Step 8c: Console 发布历史落库（publish_packages）"
HISTORY_RESP=$(curl -s -u $AUTH "$CONSOLE_URL/api/publish?page=0&size=1")
HISTORY_CHECK=$(echo "$HISTORY_RESP" | python3 -c "
import sys, json
r = json.load(sys.stdin)['content'][0]
required = ['projectCode', 'environment', 'packageVersion', 'publishedBy',
            'publishedAt', 'keyId', 'signAlg', 'metadataHash', 'policyHash']
missing = [f for f in required if not r.get(f)]
ok = r.get('status') == 'SUCCESS' and not missing \
     and r.get('environment') == 'development' and r.get('publishedBy') == 'admin'
print('ok' if ok else 'bad: status=%s missing=%s env=%s by=%s'
      % (r.get('status'), ','.join(missing), r.get('environment'), r.get('publishedBy')))" \
     2>/dev/null || echo "bad: empty history")
if [ "$HISTORY_CHECK" = "ok" ]; then pass "Publish history recorded: SUCCESS with manifest-consistent fields"; else fail "Publish history check: $HISTORY_CHECK"; fi

step "Step 9: Runtime 脚本引用执行查询 (切片 34)"
QUERY_RESP=$(curl -s -u runtime:runtime -X POST "$RUNTIME_URL/api/query" \
  -H "Content-Type: application/json" \
  -d "{\"scriptId\":\"$SCRIPT_ID\",\"traceId\":\"e2e-trace-001\"}")
QUERY_SUCCESS=$(echo "$QUERY_RESP" | python3 -c "import sys,json; print(json.load(sys.stdin)['success'])")
QUERY_ROWS=$(echo "$QUERY_RESP" | python3 -c "import sys,json; print(json.load(sys.stdin)['resultSize'])")
QUERY_TRACE=$(echo "$QUERY_RESP" | python3 -c "import sys,json; print(json.load(sys.stdin)['traceId'])")
if [ "$QUERY_SUCCESS" = "True" ]; then pass "Query executed via script reference: rows=$QUERY_ROWS, traceId=$QUERY_TRACE"; else fail "Query failed: $(echo $QUERY_RESP | python3 -c "import sys,json; print(json.load(sys.stdin).get('errorMessage','unknown'))")"; fi

step "Step 10: 裸 SQL 请求被拒绝 (切片 34)"
REJECT_RESP=$(curl -s -u runtime:runtime -X POST "$RUNTIME_URL/api/query" \
  -H "Content-Type: application/json" \
  -d '{"sql":"DELETE FROM patients WHERE id = 1","traceId":"e2e-trace-002"}')
REJECT_HTTP=$(echo "$REJECT_RESP" | python3 -c "import sys,json; print(json.load(sys.stdin).get('error',''))")
if echo "$REJECT_HTTP" | grep -q "scriptId"; then pass "Bare SQL request rejected (scriptId required)"; else fail "Bare SQL should be rejected, got: $REJECT_HTTP"; fi

step "Step 11: Console 推送下线指令，Runtime 停用激活包 (切片 38)"
DEACT=$(curl -s -u $AUTH -X POST "$CONSOLE_URL/api/scripts/deactivate" \
  -H "Content-Type: application/json" -d '{"reason":"E2E 下线验证"}')
DEACT_ST=$(echo "$DEACT" | python3 -c "import sys,json; print(json.load(sys.stdin).get('status',''))" 2>/dev/null || echo "")
if [ "$DEACT_ST" = "deactivated" ]; then pass "Console deactivate pushed, Runtime accepted"; else fail "Deactivate failed: $DEACT"; fi

step "Step 12: Console 侧写下线审计 (切片 39)"
DEACT_AUDIT_CNT=$(deactivate_audit_count "$(curl -s -u $AUTH "$CONSOLE_URL/api/audit?page=0&size=50")")
if [ "$DEACT_AUDIT_CNT" -ge 1 ]; then pass "Console audit has PACKAGE_DEACTIVATED (operator=admin, stage=console)"; else fail "Console audit missing PACKAGE_DEACTIVATED: count=$DEACT_AUDIT_CNT"; fi

step "Step 13: 下线后脚本引用执行被拒绝 (切片 38)"
QR3=$(curl -s -u runtime:runtime -X POST "$RUNTIME_URL/api/query" \
  -H "Content-Type: application/json" -d "{\"scriptId\":\"$SCRIPT_ID\",\"traceId\":\"e2e-trace-003\"}")
QR3_ERR=$(echo "$QR3" | python3 -c "import sys,json; print(json.load(sys.stdin).get('error',''))" 2>/dev/null || echo "")
if echo "$QR3_ERR" | grep -q "没有已激活"; then pass "Query rejected after deactivate"; else fail "Query should be rejected after deactivate: $QR3"; fi

step "Step 14: 重新发布新版本 + 回滚到上一版本 (切片 52)"
PUB2=$(curl -s -u $AUTH -X POST "$CONSOLE_URL/api/scripts/publish" \
  -H "Content-Type: application/json" -d "{\"scriptIds\":[$SCRIPT_ID],\"environment\":\"development\"}")
PUB2_ST=$(echo "$PUB2" | python3 -c "import sys,json; print(json.load(sys.stdin).get('status',''))" 2>/dev/null || echo "")
if [ "$PUB2_ST" = "published" ]; then pass "New version published"; else fail "Republish failed: $PUB2"; fi
RB=$(curl -s -u $AUTH -X POST "$CONSOLE_URL/api/scripts/rollback" \
  -H "Content-Type: application/json" -d "{\"reason\":\"E2E 回滚验证\"}")
RB_ST=$(echo "$RB" | python3 -c "import sys,json; print(json.load(sys.stdin).get('status',''))" 2>/dev/null || echo "")
if [ "$RB_ST" = "rolled_back" ]; then pass "Rolled back to previous signed package: $(echo "$RB" | python3 -c "import sys,json; print(json.load(sys.stdin).get('version',''))" 2>/dev/null)"; else fail "Rollback failed: $RB"; fi
QR4=$(curl -s -u runtime:runtime -X POST "$RUNTIME_URL/api/query" \
  -H "Content-Type: application/json" -d "{\"scriptId\":\"$SCRIPT_ID\",\"traceId\":\"e2e-trace-004\"}")
QR4_ROWS=$(echo "$QR4" | python3 -c "import sys,json; print(json.load(sys.stdin).get('resultSize',0))" 2>/dev/null || echo 0)
if [ "$QR4_ROWS" -ge 1 ]; then pass "Query works again after rollback: rows=$QR4_ROWS"; else fail "Query should work after rollback: $QR4"; fi

# 总结
echo ""
echo "============================================"
echo " E2E 闭环测试结果"
echo "============================================"
echo -e " 通过: ${GREEN}$PASS_COUNT${NC}"
echo -e " 失败: ${RED}$FAIL_COUNT${NC}"
echo "============================================"

if [ "$FAIL_COUNT" -eq 0 ]; then
    echo -e "${GREEN}🎉 E2E 闭环测试全部通过！${NC}"
    exit 0
else
    echo -e "${RED}E2E 测试存在失败项。${NC}"
    echo "Console log: /tmp/console.log"
    echo "Runtime log: /tmp/runtime.log"
    exit 1
fi
