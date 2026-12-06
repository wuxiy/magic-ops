# 生产凭据必填校验与 CI 密钥扫描计划（切片 40）

## 状态

已实施并验证（2026-12-05）。2026-12-06 用户复核，关闭。

人工确认：2026-12-05 用户要求“一并处理”公开仓库敏感信息排查留下的两项建议：`prod` profile 下 `DB_PASSWORD` 的默认值回退，以及 CI 密钥扫描。实施中发现切片 32 的 `RUNTIME_PASSWORD` 必填写法不生效（见“背景”），属于同一类缺陷，一并修复并在此记录。

## 背景

敏感信息排查（`docs/logs/2026/12-05.md`）发现两个 `application-prod.yml` 对 `DB_PASSWORD` 保留默认值回退（`${DB_PASSWORD:magicops}`）。核实修法时得到两个结论：

- Spring Framework 6.1.14（Spring Boot 3.3.5 所用）不支持 `${VAR:?提示}` 必填写法。`PropertyPlaceholderHelper` 把冒号后的内容一律当作默认值，`@Value` 和 `@ConfigurationProperties` 绑定两条路径都是如此。6.2.15 实测相同。
- 因此切片 32 为 Runtime 写的 `${RUNTIME_PASSWORD:?生产环境必须提供 RUNTIME_PASSWORD}` 不生效：`prod` 下未设置该变量时，Basic 认证密码就是这个公开在仓库里的字符串。原计划照此写法处理 `DB_PASSWORD`，同样不会生效。

修改前用真实 JAR、`prod` profile 和一次性 PostgreSQL 实测：

| 场景 | 结果 |
|---|---|
| Console，不设 `DB_PASSWORD`，数据库角色密码等于内置默认值 | 正常启动，Flyway 建表，`/api/scripts` 返回 200 |
| Console，不设 `DB_PASSWORD`，角色密码不是默认值 | 18 秒后以 `password authentication failed` 退出：直接拿默认密码去连库，没有配置层面的拦截 |
| Runtime，不设 `RUNTIME_PASSWORD` | 正常启动，以 `runtime` 加上仓库中公开的 `?…` 字符串访问需认证的接口返回 200 |

Compose 部署不受影响：根 `docker-compose.yml` 对三个位置都用了 compose 的 `:?` 必填语法，变量缺失时 `docker compose` 自身就会报错。受影响的是不经 Compose、直接以 JAR 运行的部署。

## 目标

- `prod` 下 `DB_PASSWORD`（Console、Runtime）和 `RUNTIME_PASSWORD`（Runtime）必须显式提供，否则启动失败，错误信息指明变量名。
- CI 对 push 和 PR 新增的提交做密钥扫描，发现即任务失败；README 公开说明的开发账号和 E2E 脚本的测试凭据不误报。
- 文档与实现一致。

关闭标准：

1. `prod` 下缺少任一必填变量时，应用在连接数据库之前退出（退出码 1），错误信息含变量名；
2. 变量齐全时正常启动；非 `prod` profile 行为不变；
3. 当前待提交的内容扫描 0 告警，未登记的凭据负例被报出；
4. `mvn test` 全量通过，H2 E2E 回归通过，`docker compose config` 通过；
5. owner doc、部署说明和基线同步。

## 已确认关键决策

- 必填校验放在代码里：`EnvironmentPostProcessor` 在 Environment 准备完成后、容器创建之前检查。这与 `KeyProvider`、`DataInitializer` 的代码级 fail-fast 一致。
- yml 不带默认值：`password: ${DB_PASSWORD}`、`password: ${RUNTIME_PASSWORD}`。
- 校验属性实际生效的值（`spring.datasource.password`、`spring.security.user.password`），不是环境变量本身，因此 `SPRING_DATASOURCE_PASSWORD`、命令行参数等覆盖方式同样被认可。
- 只拒绝缺失和空白，不拒绝特定取值。沿用历史默认值的部署需要自行决定是否轮换。
- 非 `prod` profile 不做检查。
- Console 和 Runtime 各持有一个校验类（Console 1 项，Runtime 2 项），不放进只含模型的 `magicops-core`。
- gitleaks 在 push 和 PR 上只扫描新增的提交（增量、直接拦在新泄漏进入仓库的时刻），另提供 `workflow_dispatch` 手动入口，手动运行时扫描全部历史。不做定时全历史扫描：gitleaks 版本固定后规则不变，定时重扫同一历史没有新信息。
- gitleaks 全历史扫描当前是 0 命中，但这不代表历史干净：它按规则只识别高熵凭据，排查中发现过的那份文档里的开发库密码（低熵、写在正文里）它识别不了。密码轮换仍需人工完成。
- 配置文件命名为 `.gitleaks.toml`。gitleaks 8.30.1 实测只自动识别带点前缀的文件名，`gitleaks.toml` 不传 `--config` 时不会被读取。
- 放行清单只含当前实际被报出的 4 个值，按“值”精确匹配，不按路径：这些值之外的凭据在任何文件里仍会被报出。
- Action 固定到提交哈希，gitleaks 版本固定为 8.30.1。公开仓库关闭 PR 评论、SARIF 上传和任务摘要，发现问题时只让任务失败。

## 实施切片

### 切片 40：prod 凭据必填校验、CI 密钥扫描

产物：

- Console：`init/ProdRequiredSecrets`、`META-INF/spring.factories`、测试；
- Runtime：`ProdRequiredSecrets`、`META-INF/spring.factories`、测试；
- 两个 `application-prod.yml`；
- `.gitleaks.toml`、`.github/workflows/ci.yml` 的 `secret-scan` 任务；
- 文档：`README.md`、`docs/architecture/security-and-governance.md`、`docs/context/codebase-map.md`、`docs/context/project-context.md`、`docs/design/feature-inventory.md`、`docs/backlog/README.md`、`docs/backlog/implementation-roadmap.md`、`docs/testing/known-good-baselines.md`。

关闭记录：

- 配置：两个 `application-prod.yml` 的数据库密码改为 `${DB_PASSWORD}`，Runtime Basic 密码改为 `${RUNTIME_PASSWORD}`，都不带默认值。
- 校验：Console 新增 `init/ProdRequiredSecrets`，Runtime 新增 `ProdRequiredSecrets`，各经 `META-INF/spring.factories` 注册为 `EnvironmentPostProcessor`。`prod` 下检查属性实际生效的值，缺失、空白或占位符无法解析时抛出 `IllegalStateException`，消息为 `生产环境必须提供 DB_PASSWORD` 或 `生产环境必须提供 RUNTIME_PASSWORD`。非 `prod` 不检查。
- 测试：新增 `ProdRequiredSecretsTest`，Console 9 例、Runtime 11 例。覆盖缺失、空白、提供、被其他属性源覆盖、Environment 保留无法解析的占位符、非 `prod` 不检查、读取真实 `application-prod.yml`，以及用真实 `SpringApplication` 以 `prod` 启动时在连接数据库之前失败。
- 密钥扫描：`.gitleaks.toml` 只放行 4 个值；`ci.yml` 新增 `secret-scan` 任务，并增加 `workflow_dispatch` 触发。

验证（2026-12-05）：

- 变异检查：把 `spring.factories` 的键写错，应用级启动测试全部失败（Console 1 例、Runtime 2 例）；把 yml 改回原写法，读取真实 yml 的 failsFast 用例失败（Console 1 例、Runtime 2 例），放行用例仍通过。检查后文件已恢复，并与备份逐字节比对一致。
- 修改后真实 JAR 五个场景（`prod` profile，一次性 PostgreSQL 17）：

| 场景 | 修改后 |
|---|---|
| Console，不设 `DB_PASSWORD` | 4 秒退出，`生产环境必须提供 DB_PASSWORD`，日志中没有数据库组件的输出 |
| Console，变量齐全 | 正常启动，`/api/scripts` 返回 200 |
| Runtime，不设 `DB_PASSWORD` | 3 秒退出，指明 `DB_PASSWORD` |
| Runtime，不设 `RUNTIME_PASSWORD` | 4 秒退出，指明 `RUNTIME_PASSWORD` |
| Runtime，变量齐全 | 正常启动；公开的 `?…` 字符串返回 401，`RUNTIME_PASSWORD` 返回 200 |

- `mvn -o install`：335 例通过（0 失败，12 模块全绿），较切片 39 基线 315 新增 20 例。
- H2 E2E 闭环 16 步全部通过。
- `docker compose config`：占位值通过；用空的 `--env-file` 且不提供 `DB_PASSWORD` 时三处均报必填错误。
- gitleaks 8.30.1 本地验证：

| 检查 | 结果 |
|---|---|
| 待提交内容的导出树，`.gitleaks.toml` 自动读取 | 0 告警；同一棵树不带配置是 19 处 |
| 5 个未登记凭据负例：curl 口令、云密钥对、`.env` 中的数据库密码、私钥、放行值的变体 | 全部报出 |
| 模拟单次提交包含全部工作区改动，用 Action 的原样命令 `--log-opts=-1` | 0 告警 |
| 模拟多提交 push，凭据在第一个提交里 | 报出 |
| 只删除凭据的提交 | 不误报 |
| 全部历史（39 个提交） | 0 命中 |

- CI 工作流通过 actionlint 1.7.12 检查，YAML 结构正确。
- 未执行：Docker Compose 启动和 Docker E2E（本机 Docker 守护进程未运行）。

关闭标准对照：第 1、2、4 条有上述证据；第 3 条的“当前待提交内容 0 告警、负例被报出”有本地证据，“CI 任务发现即失败”只有 Action 源码和本地等价命令为据，未在 GitHub Actions 上实际运行；第 5 条已完成。（2026-12-05 更新：PR #1 上 `secret-scan` 已实际运行并通过，日志确认加载了 `.gitleaks.toml`、扫描了 3 个提交。）

验证中发现、未在本切片处理：

- gitleaks 全历史扫描 0 命中，但它识别不了历史文档里的低熵口令，排查中发现的开发库密码属于这一类。密码仍需人工轮换。
- 工作流在 GitHub Actions 上的实际行为要等首次 push 后才能确认。（已于当日确认，见 `docs/logs/2026/12-05.md`。）

## 验证策略

- 单元测试覆盖：缺失、空白、提供、被其他属性源覆盖、非 `prod` 不检查、读取真实 `application-prod.yml`、已注册为 `EnvironmentPostProcessor`。
- 应用级测试：用真实的 `SpringApplication` 以 `prod` 启动，不提供必填变量，断言在连接数据库之前失败。
- 真实 JAR 前后对比：`prod` profile 加一次性 PostgreSQL，覆盖“修改前”三个场景和“修改后”的缺失即退出、齐全即启动。
- gitleaks：对当前待提交内容的导出树扫描（预期 0 告警）；放入未登记的凭据作负例（预期被报出）；在临时仓库中模拟“单次提交包含全部改动”的增量扫描；对全部历史做一次信息性扫描，只在日志中记录结论。
- CI 工作流：校验 YAML 语法。工作流要等 push 之后才会在 GitHub Actions 上实际运行，未运行前不声称通过。
- 回归：`mvn test`、H2 E2E、`docker compose config`。

## 风险和约束

- 涉及保护区：认证与授权（`plan-first`）、部署与环境行为（`plan-first`）。本切片只收紧，不放松任何控制。所需证据：owner doc 同步、测试、部署说明和下文的回滚路径。
- 行为变化：直接以 JAR 加 `prod` 运行、且没有设置这些变量的部署，升级后启动失败，需要补齐环境变量。Compose 部署不受影响。
- 校验早于日志系统初始化，错误信息通过启动失败的异常栈输出。
- 密钥扫描基于规则，存在误报和漏报。push 和 PR 只覆盖新增的提交。实测中 gitleaks 能报出未登记的 curl 口令、云密钥、`.env` 中的数据库密码和私钥，但识别不了历史文档里的低熵开发库密码。
- Action v3 要求 Runner 2.327.1 以上，GitHub 托管的 Runner 满足。

## 回滚

- 回退本切片的提交即恢复原行为（`DB_PASSWORD` 回落默认值、`RUNTIME_PASSWORD` 回落到不生效的占位符）。
- 需要保留新版本但暂时无法提供变量时，没有绕过开关，只能回退代码。这是有意为之。

## 暂不做

- 轮换历史中泄漏过的开发库密码（人工操作）。
- 定时全历史密钥扫描（保留手动入口）。
- 为 gitleaks 增加识别文档正文里低熵口令的自定义规则。
- 拒绝历史默认值 `magicops` 作为数据库密码。
- Docker E2E 脚本同步扩展（本机 Docker 未运行，无法验证）。
