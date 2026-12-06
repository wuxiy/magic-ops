# 安全与治理

## 核心原则

1. 生产 Runtime 只读。
2. 平台签名，Runtime 验签。
3. 脚本引用 key ID，不包含原始密钥。
4. 资源权限必须在 Runtime 执行，不能只依赖 Console。
5. 高风险动作必须审批。
6. 审计必须覆盖成功和失败路径。
7. 敏感数据进入持久日志或审计存储前必须脱敏。

## 认证

可支持身份来源：

- local accounts;
- LDAP;
- OAuth2/OIDC;
- CAS;
- existing intranet SSO.

第一版实现应从能支持角色和权限校验的最小可用认证路径开始。

第一版认证采用 Spring Security Basic。后续再评估 form login、JWT、LDAP、OIDC 或既有内网 SSO。

## 授权

使用 RBAC + 资源权限。

资源包括：

- project;
- environment;
- script/API;
- data source;
- table;
- HTTP target;
- HTTP path;
- key reference;
- publish package;
- SQL operation type;
- rollback;
- audit query;
- 诊断命令。

角色边界：

- 开发人员可以创建和调试草稿，不能直接发布到生产；
- 审批人员不能绕过签名或 Runtime 验签；
- 运维人员只能执行已审批、已发布的修复路径；
- 安全审计员可以查看记录，但不能修改脚本、审批、密钥或 Runtime 状态。

受保护操作：批准高风险数据修复、签名发布包、推送发布包到生产 Runtime、回滚生产发布包、修改 key reference、修改数据源权限、注册或变更 HTTP 目标系统、修改 SQL Guard 策略、修改审计留存或脱敏行为。最后两项没有实现，见 `docs/backlog/README.md`。
## SQL Guard 规则

默认策略：

| SQL 类型 | 默认策略 |
|---|---|
| SELECT | 允许，但限制结果大小 |
| INSERT | 需要授权 |
| UPDATE | 需要授权、WHERE、影响行数限制 |
| DELETE | 高风险，需要审批，必须有 WHERE |
| TRUNCATE | 默认拒绝 |
| DROP | 默认拒绝 |
| ALTER | 默认拒绝 |
| CREATE | 默认拒绝 |
| GRANT | 默认拒绝 |

数据修复在审批前必须 dry-run 并生成影响范围报告。

第一版数据修复约束：

- 目标业务库第一版为达梦（H2/PostgreSQL 用于开发与验证）；
- 不允许自由 UPDATE/DELETE；
- 只允许受限 SQL 模板，或单表带主键/WHERE 的写操作；
- dry-run 第一版只做 SQL 解析、权限校验、危险语句拦截和影响范围估算；
- 自第五阶段切片 30 起，修复在事务内执行：影响行数超过 `MAX_AFFECTED_ROWS`（100）即回滚并落阻断审计；
- SQL Guard 基于 JSQLParser 解析树分类（切片 30），不再使用字符串前缀匹配；
- 达梦方言行为仍需抽样验证（见第五阶段遗留事项）。

## 加解密与密钥安全

- 平台管理 key references。
- 脚本使用 `keyId`。
- Runtime 或配置的 key service 解析真实密钥。
- 日志和审计不得记录原始 key、token、password、database URL、private key 或解密后的敏感 payload。
- 第一阶段加解密支持围绕接口适配需求：SM4、AES、RSA、HMAC 和脱敏。AES-GCM 与 HMAC 见 `CryptoService`，RSA-OAEP 见 `RsaCryptoService`（切片 50），SM4 见 `SM4CryptoService`；防重放 helper（时间戳 + nonce + HMAC）见 `ReplayProtectionService`（切片 49，未接入入口）。

签名密钥装配（第五阶段切片 32 起）：

- 装配优先级：KeyStore 持久化密钥（JDK 标准 `java.security.KeyStore`，JKS/PKCS12，`magicops.sign.keystore.*`）→ 环境变量（`MAGICOPS_PRIVATE_KEY/PUBLIC_KEY`）→ 临时密钥（仅 `magicops.sign.allow-ephemeral-keys=true`）；
- Runtime 只持有公钥验签材料（ADR 0001）：环境变量模式只提供 `MAGICOPS_PUBLIC_KEY` 即可装配（`magicops.sign.require-private-key=false`），取私钥会抛异常；Console 保持缺省，缺少私钥启动失败。编排不得给 runtime 服务传递签名私钥，`make lint` 检查；
- prod profile 强制 `allow-ephemeral-keys: false`：无任何持久化密钥时启动 fail-fast，错误信息附修复路径；
- KeyStore 模式下全部别名进入信任集，支持密钥轮换过渡期内新旧 keyId 共存验签；
- 仓库内不落真实凭据：compose 一律 `${VAR:?}` 必填引用，凭据经 `.env`（不入库）注入，仓库只保留 `.env.example` 模板；CI 用 gitleaks 扫描新增提交（见“仓库密钥扫描”）。

生产凭据必填（切片 32 引入，切片 40 修正并补齐）：

- `prod` profile 下数据库密码（`DB_PASSWORD`，Console 与 Runtime）和 Runtime Basic 认证密码（`RUNTIME_PASSWORD`）必须显式提供。缺失或为空白时启动失败，错误信息指明变量名。
- 检查由 Console 和 Runtime 各自的 `ProdRequiredSecrets` 完成。它经 `META-INF/spring.factories` 注册为 `EnvironmentPostProcessor`，在 Environment 准备后、容器创建前执行，先于任何数据库连接。非 `prod` profile 不检查。
- 配置文件中这两个密码不带默认值。不要用 `${VAR:?提示}` 表达必填：Spring Framework 6.1 把冒号后的内容当作默认值，变量缺失时不会报错。切片 32 为 `RUNTIME_PASSWORD` 写的这种占位符因此不生效，变量缺失时 Basic 认证密码是一个公开在仓库里的字符串；切片 40 改为上述检查。
- 检查的是属性实际生效的值（`spring.datasource.password`、`spring.security.user.password`），所以 `SPRING_DATASOURCE_PASSWORD`、命令行参数等覆盖方式同样被认可。
- 只拒绝缺失和空白，不拒绝特定取值。历史部署如果沿用了旧的内置默认值 `magicops`，需要自行决定是否轮换。

## 审计可靠性

审计类型：

- 操作审计；
- 执行审计；
- 发布审计；
- 审批审计；
- 安全审计；
- 诊断审计（切片 42 起：命令执行与拒绝）。

高风险操作在关键审计写入失败时必须被阻断。

发布与下线在 Console 侧写入的关键审计（切片 39）：

- 签名完成后、推送前写 `PACKAGE_SIGNED`；这条写入失败即阻断发布，不向 Runtime 推送；
- Runtime 接受发布包后写 `PACKAGE_PUSHED`；推送被拒绝时只有签名记录；
- Runtime 接受下线后写 `PACKAGE_DEACTIVATED`，实体记为 `active`，详情带 `stage: console`，以区别于 Runtime 侧带包版本的同名事件。

三条记录的操作人均为登录用户，实体类型为 `PublishPackage`。

只有当关键审计信封已经持久化后，大体量执行详情才可以异步写入。

审计失败分级：

- 发布、审批、签名、Runtime 加载、数据修复：关键审计失败即阻断；
- 诊断命令执行：关键审计失败即阻断，命令输出不返回；审计在命令下发之后写入；
- 动态查询：关键执行审计失败默认阻断，后续引入本地可靠队列后才可放宽；
- HTTP 接口适配：外部写入或推送类调用审计失败即阻断，纯查询类调用按风险等级处理；
- 第一版不实现本地可靠队列，审计存储短暂不可用时不做静默降级。

## 敏感数据脱敏

规则只有一份：`magicops-core` 的 `SensitiveDataMasker`（切片 45），审计落库、Runtime 响应、脚本脱敏函数和诊断输出共用。至少脱敏：

- ID card number;
- phone number;
- medical insurance card number;
- medical card number;
- patient name;
- address;
- token;
- password;
- secret;
- private key;
- 数据库连接串。

## 诊断（Arthas）

诊断中心随 Console 提供，默认模拟态。命令只能来自模板，禁止自由执行模板之外的任意 Arthas 命令（见 `docs/architecture/module-boundaries.md`）。

权限：

- 诊断会话创建：`diagnosis:session:create`（运维人员 + 平台管理员）。WebSocket 握手按同一权限码校验，且只能连入本人的会话；
- 会话的操作人取登录用户，不取请求体自报的身份；
- 命令模板管理：`diagnosis:template:manage`（平台管理员）；
- 诊断审计查看：`diagnosis:audit:read`（安全审计员 + 平台管理员）。没有该权限的角色，在通用审计接口里也看不到诊断审计；
- 高风险命令审批：`diagnosis:command:approve`（平台管理员）。尚未实现。

命令按风险分级控制。LOW 直接执行已实现，其余三档尚未实现：

| 风险等级 | 命令示例 | 控制策略 |
|---|---|---|
| LOW | thread、dashboard、jvm | 直接执行 |
| MEDIUM | trace、watch、monitor | 记录审计，限制执行频率 |
| HIGH | jad（反编译）、sc/sm | 需要额外审批 |
| CRITICAL | retransform、redefine、stop | 需要多人审批，默认拒绝 |

- 会话超时缺省 30 分钟（可设 0 到 1440），超时后一分钟内自动关闭为 `TIMEOUT`；
- 诊断输出在存储和展示前必须经 `OutputMaskingService` 脱敏，规则同“敏感数据脱敏”；堆栈里的类名、包名按 `magicops.diagnosis.masking.class-patterns` 配置遮蔽，未配置时不遮蔽；
- 诊断审计记录命令、参数、输出摘要、操作人和时间。输出摘要只记脱敏后输出的字符数和 SHA-256，不落原文：Arthas 输出可能带患者对象，按字段名和号码模式的脱敏挡不住正文。

尚未实现的需求见 `docs/backlog/README.md`：风险分级控制与审批、诊断持久化与输出归档、诊断报告导出、命令模板版本管理。

## 双轨与执行路径（切片 34）

magic-editor（magic-api 原生）与 MagicOps 发布链路是两条独立路径。双轨决策采用方向 A：

- magic-editor 仅用于在线调试，不在生产承担执行；
- 生产执行必须走发布链路：Console 审批 -> 签名 -> 推送 -> Runtime 验签激活 -> 脚本引用执行。
- Runtime 执行端点采用脚本引用模式，拒绝裸 SQL/裸目标调用（请求只携带 `scriptId`，执行内容来自已签名发布包）。

日常运营人员若在编辑器写脚本直接跑，治理链条不生效；生产执行必须经发布链路强制。

## 网络边界

- Console 只部署在管理网或运维网。
- Runtime 部署在业务网或生产网。
- Console 通过认证通道向 Runtime 推送已签名发布包。自第五阶段切片 32 起，收包端点强制共享密钥认证（`X-MagicOps-Push-Secret`，环境变量 `MAGICOPS_RUNTIME_SHARED_SECRET`）：缺失或不匹配返回 401；prod 未配置密钥时 fail-closed 拒绝所有推送。
- Runtime 不得暴露编辑端点。
- Arthas Tunnel Server 独立部署在生产网，只接受管理网的连接，不得暴露到公网或互联网。

## 仓库密钥扫描（切片 40）

- CI 的 `secret-scan` 任务（`.github/workflows/ci.yml`）在 push 和 PR 上用 gitleaks 扫描新增的提交，发现即任务失败；手动运行（`workflow_dispatch`）时扫描全部历史。
- Action 固定到提交哈希，gitleaks 版本固定。公开仓库只让任务失败，不在 PR 上评论，不上传报告，不生成任务摘要。
- 放行清单在仓库根目录的 `.gitleaks.toml`，必须带点前缀，gitleaks 才会自动读取。清单按“值”精确匹配，只含 README 公开的开发账号和 Docker E2E 脚本的测试凭据。新增放行前先确认该值可以公开，并在提交说明里写明来源。
- 规则扫描有盲区。它能报出未登记的 curl 口令、云密钥、`.env` 中的数据库密码和私钥，但识别不了文档正文里的低熵口令。“仓库内不落真实凭据”仍然依靠评审，不能依赖扫描。
