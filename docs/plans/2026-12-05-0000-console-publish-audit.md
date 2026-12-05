# Console 发布与下线审计补全计划（切片 39）

## 状态

已关闭（2026-12-05）。人工确认：2026-12-05 用户要求处理 README 审核中发现的“Console 侧发布和下线操作没有审计记录”，以及发布接口的错误码和前端依赖漏洞。关闭记录见文末。

## 目标

- Console 侧的发布（签名、推送）和下线操作写入审计，操作人为登录用户。
- 发布接口对不存在的脚本返回 404，而不是 500。
- 两个前端依赖的已知漏洞按语义化兼容范围修复。

关闭标准：

- 发布成功后 Console 审计中存在 `PACKAGE_SIGNED` 和 `PACKAGE_PUSHED`，操作人为登录用户，实体为发布包版本；
- 推送被 Runtime 拒绝时只有 `PACKAGE_SIGNED`，没有 `PACKAGE_PUSHED`；
- 关键审计写入失败时发布被阻断，不向 Runtime 推送（负例测试）；
- 下线成功后 Console 审计中存在 `PACKAGE_DEACTIVATED`，带操作人和原因；下线失败时不写；
- 发布接口对不存在的脚本返回 404，响应体形状不变；
- 两个前端 `npm audit` 的可兼容修复项清零，`npm run build` 通过；
- `mvn test` 全量通过，H2 E2E 回归通过。

## 已确认关键决策

- 使用已定义的 `PACKAGE_SIGNED`、`PACKAGE_PUSHED`、`PACKAGE_DEACTIVATED` 事件类型，不新增类型，不改审计模型。
- `PACKAGE_SIGNED` 在构建签名完成后、推送前写入。它与 `PACKAGE_PUSHED`、`PACKAGE_DEACTIVATED` 一样是关键审计：写入失败抛出异常。发布前的这条写入失败即阻断发布。
- `PACKAGE_PUSHED` 只在 Runtime 接受（2xx）后写入。推送失败时审计里只有 `PACKAGE_SIGNED`，即“已签名、未推送”。
- `PACKAGE_DEACTIVATED` 只在 Runtime 接受下线后写入。Console 不知道被下线的包版本，实体 ID 记为 `active`，详情带 `stage: console`，以便与 Runtime 写入的同名事件（`stage: deactivate`，带版本）区分。
- 404 只针对 `IllegalArgumentException`（脚本或版本不存在），与全局异常处理对其他接口的处理一致。其他失败的响应码不变。
- 前端依赖只做语义化兼容的升级。需要跨大版本才能修复的项单独评估，构建或类型检查不通过就回退。

## 实施切片

### 切片 39：Console 发布与下线审计、发布接口错误码、前端依赖

目标：

- `ScriptController.publish()` 在签名后写 `PACKAGE_SIGNED`，推送成功后写 `PACKAGE_PUSHED`；
- `ScriptController.deactivate()` 在 Runtime 接受后写 `PACKAGE_DEACTIVATED`；
- `publish()` 对 `IllegalArgumentException` 返回 404；
- 两个前端执行依赖升级；
- H2 E2E 补充发布、下线的审计断言。

产物：

- `ScriptController` 及其测试；
- `docs/testing/e2e/e2e-closed-loop-test.sh` 的审计断言；
- 两个前端的 `package-lock.json`。

关闭记录：

- 审计：`ScriptController` 注入 `AuditService`。`publish()` 在 `buildAndSign` 之后写 `PACKAGE_SIGNED`，推送成功后写 `PACKAGE_PUSHED`；`deactivate()` 在 Runtime 接受后写 `PACKAGE_DEACTIVATED`（实体 `PublishPackage:active`，详情带 `reason`、`runtimeUrl`、`stage: console`）。三条均为关键审计，操作人为 `CurrentActor.username()`。
- 错误码：`publish()` 对 `IllegalArgumentException` 返回 404，响应体仍是 `{"status":"error","message":…}`。其他异常不变，仍为 500。
- 顺带修正：下线请求的 `reason` 为 `null` 时取缺省值“未提供”，不再在 Runtime 已下线后因 `Map.of` 拒绝 null 而返回 500。
- 前端依赖：两个前端执行 `npm audit fix`，并把 `vue-tsc` 从 `^2.2.0` 升到 `^3.3.14`（只要求 TypeScript ≥ 5.0，项目为 5.6.3）。`package.json` 只改了 `vue-tsc` 一行。升级后 vite 6.4.6、vue 3.5.47、axios 1.22.0，`npm audit` 为 0。
- 测试：新增 `PublishAuditTest`（6 例，MockMvc 加 JDK HttpServer 充当的 Runtime 桩）和 `ScriptControllerPublishTest`（3 例，含“关键审计写入失败则不推送”的负例）。
- H2 E2E：`e2e-closed-loop-test.sh` 增加发布审计断言，并补上下线、下线审计、下线后拒绝执行三步，由 12 步变为 16 步。

验证（2026-12-05）：

- `mvn test`：315 例通过（0 失败，12 模块全绿），较切片 38 基线 306 新增 9 例。
- H2 E2E 闭环 16 步全部通过。
- README“走通一次发布链路”的命令照抄重跑，输出不变；发布不存在的脚本返回 404。
- Console 审计接口可查到 `PACKAGE_SIGNED`、`PACKAGE_PUSHED`、`PACKAGE_DEACTIVATED`，操作人为 admin，均为关键审计。
- 两个前端 `npm ci && npm run build` 通过；注入类型错误时 `vue-tsc` 3 仍能报出 TS2322，确认类型检查没有被跳过。
- 无头 Chrome 实测：Portal 正常；控制台用真实表单登录后，审批管理、审计查询、用户管理、密钥管理、发布历史五个页面均能打开，审计查询页显示出发布包审计记录，诊断中心终端正常渲染，全程无控制台报错和失败请求。
- 未执行 Docker E2E（本机 Docker 守护进程未运行）。

后续修复（2026-12-05）：

- PR #1 合并后，`main` 上的一次 CI 运行中 `PublishAuditTest.deactivateAcceptedByRuntime_recordsOperatorAndReason` 偶发失败。用例用 `System.nanoTime()` 生成唯一的下线原因，值为 11 位数字时被 `AuditMaskingService` 当作手机号打码，按原值查不到记录。唯一原因改为类内自增序号；修复后该类连跑 8 次通过，全量 335 例通过。详见 `docs/logs/2026/12-05.md`。

验证中发现、未在本切片处理（已登记 backlog）：

- 发布流程不写 `publish_packages` 表，“发布历史”页始终为空。
- Console 限流把静态资源计入每 IP 每分钟 60 次，连续整页刷新会返回 429；429 响应的中文提示被写成问号。

## 验证策略

- 集成测试用 MockMvc 加一个本地桩 Runtime，覆盖发布成功、推送被拒、下线成功、下线失败、脚本不存在五条路径。
- 单元测试用会抛异常的审计服务，验证关键审计写入失败时不推送。
- `mvn test` 全量回归。
- H2 E2E 回归，并在发布和下线后查询 Console 审计接口。
- 两个前端重新构建，确认类型检查和打包通过。

## 风险和约束

- 发布和审计都在保护区（审批、签名与发布；审计可靠性）。本切片只增加审计写入和修正错误码，不放松任何控制。
- 推送成功后写 `PACKAGE_PUSHED` 若失败，响应是 500，但 Runtime 上发布包已经生效。这与 Runtime 侧加载、下线的既有做法一致：事后审计无法回滚已发生的动作。此处保持现状，不新增响应状态。
- 审计写入加在控制器现有的发布流程里，没有把流程下沉到服务层，避免扩大改动范围。

## 暂不做

- Console 侧脚本状态在发布后的变更审计（发布本身不改变脚本状态）。
- 给审计记录补充 traceId。
- 修复需要跨大版本升级才能解决的开发期依赖漏洞，除非升级后构建和类型检查全部通过。
- Docker E2E 脚本的同步扩展（本机 Docker 未运行，无法验证）。
