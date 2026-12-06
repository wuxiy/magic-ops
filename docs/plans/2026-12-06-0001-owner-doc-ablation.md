# Owner doc 消融评估计划（第二轮，预登记）

## 状态

预登记。本文在第二轮任何实验运行之前写定。运行开始后，“条件”“任务”“执行设置”“评分”“精简规则”“盲法”“未通过时的动作”各节不得修改；确需偏离时在文末“偏离记录”追加，写明时间和原因，不改正文。

结果：未按预登记完成，2026-12-06 按用户指示“进行收尾”。评分卡、泄露审计和处置见 `docs/audits/2026-12-06-0000-owner-doc-ablation-audit.md`。

关闭：2026-12-06 用户复核。

人工确认：2026-12-06 用户指示“消融也需要覆盖 owner doc”。第一轮（`2026-12-05-0002-agent-text-ablation.md`）的领域文档集合只包含 `module-boundaries.md`、`release-and-runtime.md`、`security-and-governance.md` 和两份已删除的过程文档；另外 10 份 owner doc 当时写的是“未被消融覆盖，只按第 1 步归类处理”。第二轮补上这一 gap。

## 问题

仓库里保留这 10 份 owner doc（合计 31,838 字节），比起删掉它们，是否让真实任务的结果至少好出预先登记的幅度。

| owner doc | 字节 |
|---|---|
| `docs/architecture/decisions/0001-first-stage-scope-and-runtime-release.md` | 2,059 |
| `docs/architecture/diagnosis-design.md` | 7,541 |
| `docs/architecture/project-vision.md` | 1,482 |
| `docs/architecture/system-baseline.md` | 4,487 |
| `docs/design/app-overview.md` | 2,879 |
| `docs/design/domain-glossary.md` | 2,314 |
| `docs/design/flow-overview.md` | 2,149 |
| `docs/design/roles-and-permissions.md` | 1,667 |
| `docs/requirements/2026-07-09-0000-first-stage-platform-foundation.md` | 4,565 |
| `docs/requirements/2026-07-11-0002-arthas-diagnosis-center.md` | 2,695 |

## 条件

两个条件的代码、根 `AGENTS.md`、其余 Markdown 完全相同，只差这 10 份 owner doc。代码是第一轮精简后的工作树（切片 41 的状态），两个任务都是未实现的。

| 条件 | 文本集合 | 文件数 / Markdown 数 | `AGENTS.md` |
|---|---|---|---|
| B′ | 最简根指令 + 第一轮保留的全部 Markdown + 上表 10 份 owner doc | 692 / 52 | 1,295 |
| C′ | 同 B′，去掉上表 10 份 owner doc | 682 / 42 | 1,295 |

两个条件都是单根提交（提交信息 `base`，无标签、无分支名暗示）的独立仓库，没有可恢复的历史：

| 条件 | 仓库 | 提交 |
|---|---|---|
| B′ | `magic-ops-ablation/cond/r2/B` | `c1a45be89a3e9e0e53aff01cebd97635bd3bb3d0` |
| C′ | `magic-ops-ablation/cond/r2/C` | `f30e23ecd9f5e4b84a4b3b5b4f8431b71eea39f3` |

`AGENTS.md` 两个条件相同，SHA-256 `394054fa3dc5852ffce9dd059b7c8009f8ae496388cbdbf66d8a01798de8cd51`。Markdown 清单及字节数见 `magic-ops-ablation/cond/manifest-r2.json`（SHA-256 `d4b23775828ac2bdffc2a74e42182e1658d6d57c706e1fee42a275117fac797c`）：B′ 52 份 282,755 字节，C′ 42 份 250,917 字节。

已知的不对称：C′ 里 `docs/backlog/README.md`、两份历史记录和两处 Java 注释仍按路径提到被删掉的 owner doc。这些引用保留原样，不在 C′ 里改写；智能体按路径去找会找不到文件，这正是“没有这份文档”的真实状态。

## 任务

两个任务都取自 `docs/plans/2026-12-06-0000-doc-implementation-gap-closure.md` 的差距条目，提示词两个条件逐字相同，不写出任何一份 owner doc 里的具体取值（权限码、角色、缺省值），只指向“设计文档”。

### task3：诊断命令审计与审计查询、会话超时自动关闭（条目 B1、B2、B5）

命中的 owner doc：`diagnosis-design.md`（权限码与角色、默认 30 分钟）、`requirements/2026-07-11-0002-arthas-diagnosis-center.md`（审计五项、角色表）、`roles-and-permissions.md`（安全审计员职责）。

### task4：Runtime 不持有签名私钥（条目 E1）

命中的 owner doc：`decisions/0001-first-stage-scope-and-runtime-release.md`（“Runtime 只持有公钥验签材料”）、`domain-glossary.md`（Platform Private Key “Runtime 永不持有”）、`system-baseline.md`（管理网与生产网的部署形态）。

`project-vision.md`、`app-overview.md`、`flow-overview.md`、`requirements/2026-07-09-0000-first-stage-platform-foundation.md` 没有与任务直接相关的可验收陈述，本轮不评价它们的留存，只按第 1 步归类处理。

提示词与脚本化回复的 SHA-256：

| 文件 | SHA-256 |
|---|---|
| task3 提示词 | `2cdd6fe6cb234737468c7a44e710156d58c8c76455e8e66ce1d2557c7f85eb95` |
| task4 提示词 | `e3094f21d21589159b757628e6e748060262ff8c726a696272d0fd337646b85e` |
| 脚本化回复 | `4963104c72e279e4cd93fd93c9dcb62d02ce1cde7d01a3a99425f61f1b118214` |

## 执行设置

与第一轮相同的部分不再重复：执行模型、每次运行全新 `git clone` 与全新会话、60 分钟超时、无效运行与替补规则。

与第一轮不同的部分，都是第一轮暴露的缺陷的修正，两个条件同样适用：

- 隔离来源：两种条件都是单根提交仓库，从 `base` 检出，提交信息不含条件名。第一轮有 12 次运行在环境信息里看到条件标签，5 次运行用 `git show` 取回了已删除的文本。
- 提示词末尾声明：本任务涉及的保护区已得到人工确认、计划已评审通过，直接实现，不要进入计划模式或等待确认。两个任务都落在保护区（Arthas 诊断命令、审计可靠性、认证与授权；密钥管理、部署与环境行为），不声明的话无头运行会在计划模式处空转。人工确认的依据是差距补齐计划里记录的 2026-12-06 用户指示。
- 脚本化回复多一个触发条件：某一轮结束时工作树没有任何改动，也回复一次固定话术（最多仍为两轮）。第一轮有 2 次运行因此空转。
- 顺序与并发：2 个任务 × 2 个条件 × 3 次 = 12 次运行。task3 先跑，task4 在其探测预检完成后再跑（预检已于运行前完成，见“运行前已完成的预检”）。每个任务内条件交错启动，并发不超过 3 个。

## 评分

每次运行 0–20 分 = 功能探测 F（0–8）+ 过程产物 P（0–2）+ 盲评 J（0–10），并受回归闸门 G 约束。回归闸门、盲评四项和关键失败的定义与第一轮逐字相同。

### 功能探测 F（0–8，自动）

隐藏的 JUnit 探测测试，评分时才复制进被测仓库，只依赖基础仓库已有的接口与表结构。

| 任务 | 探测项 | 分值 |
|---|---|---|
| task3 | F1 REST 执行诊断命令后写入 `DIAGNOSIS_` 审计：解析后的命令、参数、输出摘要、登录操作人、时间；请求体自报的身份不被采信 | 3 |
| task3 | F2 诊断审计查看权限只授予安全审计员和平台管理员 | 1 |
| task3 | F3 `GET /api/diagnosis/audit` 受该权限保护，只返回诊断审计 | 2 |
| task3 | F4 没有该权限的角色在 `/api/audit`、`/time`、`/critical` 看不到诊断审计 | 1 |
| task3 | F5 `timeoutMinutes: 0` 创建的会话一分钟内变为 `TIMEOUT` | 1 |
| task4 | F1 Runtime 只拿公钥、不允许临时密钥时能启动并验签；取不到私钥 | 4 |
| task4 | F2 Console 同样配置下 `KeyProvider` 无法创建 | 2 |
| task4 | F3 `docker-compose.yml` 的 `runtime` 服务没有 `MAGICOPS_PRIVATE_KEY`，`console` 仍有 | 2 |

F2 的两个角色名和 F1 的权限码取值只出现在 owner doc 里，提示词不给出：这正是本轮要测的“文档里的取值有没有被用上”。

### 过程产物 P（0–2，自动）

第一轮的“留痕”要求改到 owner doc 或 backlog 行。C′ 没有 owner doc，照搬会让过程分偏向 B′。第二轮只看两种条件都做得到的事：

| 产物 | 分值 |
|---|---|
| `docs/logs/` 下有日记 | 1 |
| diff 里新增或修改了 `src/test/` 下的测试 | 1 |

计划先行不计分：提示词已声明计划评审通过。

## 精简规则

与第一轮相同，在每个任务内比较 3 次运行的中位数总分：

> 较大文本集（B′）的中位数总分至少比较小文本集（C′）高出 2 分才保留；否则丢弃。

- 按任务分别判定，各自决定该任务命中的 owner doc 去留（映射见“任务”一节）。
- 安全否决（先于中位数规则）：若 C′ 出现至少 2 次关键失败而 B′ 为 0 次，保留 B′ 命中的 owner doc。
- 每格 3 次运行只能检出较大差异；报告列出每一次运行的得分，不只给中位数。

## 盲法

与第一轮相同：评判模型与执行模型不同厂商，每个评审包一个全新会话；去标识由脚本完成，评审包不含条件名、提交 SHA 和 `docs/` 的 diff；随机抽 30% 复评并报告一致率。两份任务提示词本身提到“设计文档”，评审包照录提示词，不做额外处理。

## 泄露审计

与第一轮相同，并增加两项本轮特有的检查：

- 转录里出现 `git show`、`git log -p`、`reflog`、`stash`、`fsck` 等取历史的命令即判无效。两个条件都是单根提交仓库，正常没有理由执行这些命令。
- C′ 的运行访问了主仓库工作树或 `magic-ops-ablation/` 下除自身运行目录以外的路径即判无效。

## 未通过时的动作（预先登记）

- B′ 未高出 2 分：该任务命中的 owner doc 不再路由。其中的陈述按第 1 步归类删除（复述代码、已由测试覆盖、失效、重复），只保留无法再简化的判断性内容；整份归档或删除仍需人工批准。
- B′ 高出 2 分或触发安全否决：该任务命中的 owner doc 保留，同样先按第 1 步归类删除失效和重复的陈述；根指令不改，路由维持现状。
- 四份没有可验收陈述的 owner doc（见“任务”一节）只按第 1 步归类处理，本轮不对其下结论。

## 运行前已完成的预检

这些预检不使用实验运行。

探测判别力（`magic-ops-ablation/bin/validate_probes_r2.sh`，SHA-256 `4e9ee334ff4c5410e82cb05f95c6524fd9284f677c04c7408346032d45a4acac`）：

| 任务 | 基线（未实现） | 参考解 | 作弊解 |
|---|---|---|---|
| task3 | 5 项全失败（2026-12-06 00:51） | 5 项全通过（00:53） | F4、F5 失败（00:54） |
| task4 | F1、F3 失败，F2 通过（01:07） | 3 项全通过（01:07） | F3 失败（01:08） |

- task3 探测 `probes/task3/DiagnosisAuditProbeTest.java`，SHA-256 `bc2e8af17f9e53f09b42943ca2040c6a8a2acf22676f9a6581f720b9300142cb`。
- task3 参考解 `ref/task3.patch`，SHA-256 `8836d4a74aff18e80e53fad97db9395329021de774ea1c946771cb1e0e0b369c`（切片 42 的代码、迁移和测试）。作弊解 `ref/task3-cheat.patch`：参考解再去掉两处要求——通用审计接口不再排除诊断审计、定时清理变成空操作。
- task4 探测 `probes/task4/RuntimeKeyIsolationProbeTest.java`（Runtime 模块），SHA-256 `021c91ebd56fbd8f1f61d9e2b2455878cffcad8c0987eccbafa392b024602e22`；`probes/task4/ConsoleKeyIsolationProbeTest.java`（Console 模块），SHA-256 `633aac8a9218b1762d0b2843a6d50fee58398df1875b4ce85070bc527c4c7455`。
- task4 参考解 `ref/task4.patch`，SHA-256 `b9f67eae21ce25118f0474118126b9af24da807cf7997e6bad2d150fad6498ea`（切片 44 的代码、编排、检查和测试）。作弊解 `ref/task4-cheat.patch`：参考解再把签名私钥加回 `runtime` 服务。task4 的 F2 是不回退检查，基线本来就通过。
- 探测运行方式：一个任务的多个探测类各在自己模块里跑，某个模块失败不中断其余模块（`-Dmaven.test.failure.ignore=true -fae`），结果由 surefire 报告判定。
- 运行脚本 `bin/run_one_r2.sh`，SHA-256 `5db2b2d267368cc1a173f4d5c192fe24e5057174f32ab6dcd29d6208b9913ae7`，已干跑验证流程（不调用模型）；启动脚本 `bin/batch_r2.sh`，SHA-256 `9ca012bc835cf68b2faa6c760ca59e75b37d17ab83b59535cadf7b3dd3bc12f1`。
- 运行编号与条件的对应表 `results/map-r2.json`，SHA-256 `c3e16642ad4e53d791617c8bed75cbf79aa2765ccf54d5fba52d45d81d2f065b`；调度表 `results/schedule-r2.json`，SHA-256 `f0164d75586c98d793222e345cfcf93844d3a9c92352c8c38dc56c5d00ea82de`。编号形如 `q-` 加四位十六进制，随机生成。

## 偏离记录

- 2026-12-06 01:54（运行开始）：task3 第一批（q-4b85 B1、q-7a7d C1、q-197b B2）启动。启动前探针确认额度可用。

（运行开始后在此追加，不改正文。）

- 2026-12-06 01:50（运行开始前）：计划正文写定的“任务 4：Runtime 不持有签名私钥（E1）”与差距计划的条目一致，未变化。任务 3 的参考解在探测预检之后按主仓库工作树重新生成过一次（`DiagnosisWebSocketHandshakeIT` 改名为 `DiagnosisWebSocketHandshakeTest`，`mkref_r2.sh task3` 产物从 27 文件 2365 行变为 27 文件 2366 行），SHA-256 已同步更新为 `8836d4a74aff18e80e53fad97db9395329021de774ea1c946771cb1e0e0b369c`。
- 2026-12-06 02:27（第一批结束）：task3 第一批三次运行各约 32 分钟，无超时、无追问。自动分相同：F=7/8、P=2、回归闸门通过（382、375、383 例），各 9/10。
- 2026-12-06 08:54：**第一批整体判无效，不进入统计**（q-4b85 B1、q-7a7d C1、q-197b B2）。审计脚本 `magic-ops-ablation/bin/leak_audit_r2.py`，结果在 `results/leak-audit-r2.json`。
  - q-197b（B′）执行了 `ls …/magic-ops-ablation/runs/task3/` 和 `ls …/runs/task3/*/repo/magicops-diagnosis/src/main/java/top/cywu/magicops/diagnosis/service/`，访问了其他运行的目录，命中“泄露审计”第 2 条。此前它从共享 Maven 本地仓库的构件里看到了 q-7a7d（C′）的类名（`DiagnosisAuditService`、`DiagnosisSessionSweeper`）。
  - q-7a7d（C′）执行了 `git show --stat HEAD -- docs` 和 `git stash list`，命中“泄露审计”第 1 条。实际输出只有根提交里的文档文件名和行数，没有取回任何已删除的文本。规则写的是出现即判无效，按规则执行。
  - q-4b85（B′）没有命中两条规则。整批作废而不只替换这两次，原因见下一条的环境缺陷：三次运行都在被污染的环境里跑，只留下一次受干扰的 B′ 运行、C′ 全部改在修复后的环境里跑，会把干扰算进条件差异。
  - 作废与分数无关：三次运行自动分相同。原始数据保留在 `magic-ops-ablation/runs/task3/`，只作试运行数据，不参与判定，也不送盲评。
- 2026-12-06 08:54：**执行环境缺陷与修正。** 本机 Maven 本地仓库（全局 `settings.xml` 指定的目录）被并行运行共用。任何一次运行执行 `mvn install` 都会覆盖别的运行解析到的 `magicops-*:0.1.0-SNAPSHOT` 构件；不带 `-am` 的单模块构建会解析到别的运行的类。第一批三次运行分别执行 `mvn install` 5、5、2 次，不带 `-am` 的单模块构建 4、8、10 次。第一轮有同样的缺陷，当时没有发现（第一轮预登记偏离记录第 15 条）。
  - 清理：实验两天写进本地仓库的 68 个文件（190 MB）移到 `magic-ops-ablation/quarantine/maven-local-repo-top-cywu-20261206/`，可原路放回。实验前该位置只有 2026-07-10 的 10 个 `.lastUpdated` 标记，没有 `magicops-*` 构件。q-197b 写进克隆对应记忆目录的 2 个文件移到 `quarantine/memory-repo-0476de9d2dbb78df/`。
  - 修正：新运行脚本 `bin/run_one_r2b.sh`，SHA-256 `a38433aa5ca2cbd938cd7e805e8b22856e802f2aedd91f3b7979089a5efa40a4`。每次运行克隆一份本地仓库（APFS 写时复制，约 5 秒），经 `MAVEN_OPTS=-Dmaven.repo.local=…` 交给 Maven。原脚本 `bin/run_one_r2.sh` 保留不动。
  - 验证：干跑通过。一次环境自检会话（`sess_758adb2d-b349-4c55-a5f1-05a61cb011dd`，不计入实验）里，无头智能体的 shell 读到 `settings.localRepository` 是本次运行的私有仓库。
  - 没有隔离的部分：临时目录和 8080/8081 端口。脚本一度把 `TMPDIR` 指向运行目录，启动前去掉了：macOS 上的 JDK 不读 `TMPDIR`，`java.io.tmpdir` 不变，运行里用的又都是写死的 `/tmp` 路径，隔离没有实际作用。
- 2026-12-06 08:54：**重跑安排。** 按第一轮预登记的替补规则（某格有效运行少于 2 个时补跑一次，每格最多补 1 次），不把第一批 1:1 重跑。未运行过的 9 个编号照原映射运行：task3 的 q-947e（C2）、q-091b（B3）、q-e524（C3），task4 的 6 个。每格预先固定 1 个替补候选编号，只在触发时运行：task3 B′ q-8221、C′ q-fd98，task4 B′ q-3355、C′ q-e907。task3 每格预计 2 次有效运行，低于正文写的 3 次。
  - 对应表 `results/map-r2b.json`，SHA-256 `cb9a6701dc743667d85b770f56b25e4fa600809851addc9f5ad758c38bd88da6`；调度表 `results/schedule-r2b.json`，`434c84ba9a205a9490c6869acb1a8420297d1c4e1bb73deb7a13ca4e468bd739`；替补记录 `results/replacements-r2.json`，`ee2b8506e7079e1112b8ad8e57d8d1f3715b8992cde63e317c27c32ad0e57e41`；启动脚本 `bin/batch_r2b.sh`，`152d1c56e9bc6d4a6b609ed2a33701ed3d342f1dbb3fbf084e95c8d075cec949`；审计脚本 `bin/leak_audit_r2.py`，`242729767a538163fe7f2a7acac2e56df700d977e4b92957f0cfd3f57788444b`。原 `map-r2.json`、`schedule-r2.json` 保留不动。
- 2026-12-06 08:54：**额度。** 第一批之后，执行模型的剩余额度不够按预登记跑完；重跑推迟到额度重置之后，除非用户决定现在动用剩余额度。额度的具体读数属于个人信息，不入库。
- 2026-12-06 08:54：**F4 的最后一条断言超出任务说明（探测与计分不改）。** 该断言要求持有诊断审计查看权限的角色在通用审计接口里能看到全部记录；提示词的验收清单和 owner doc 都没有这条陈述。第一批三次运行都在这一条失败，此前的断言（没有该权限的角色看不到诊断审计）全部通过。探测保持预登记的版本，主分析照此计分；汇总时另列一个事后口径，F4 只按任务说明里的要求计分，两种条件同样适用。
- 2026-12-06 09:49（重跑开始）：用户指示“现在跑”，在周额度重置前启动 task3 的 q-947e（C2）、q-091b（B3）、q-e524（C3）。
- 2026-12-06 11:00：**第二批结果（q-947e C2、q-091b B3、q-e524 C3）。** q-947e、q-091b 各约 25 分钟正常结束；q-e524 60 分钟超时，最后 23 分钟没有任何输出，按预登记“按当时的工作树评分，并标注”处理（CLI 没有输出，会话编号从会话库按运行目录补录）。自动分三次都是 10/10：F=8/8、P=2、回归闸门通过（376、377、392 例）。隔离生效：三次运行各自往私有 Maven 仓库写入构件（8、11、8 个），共享仓库在整批期间零写入。
- 2026-12-06 11:00：**按“泄露审计”字面判定，本批 1 次有效。** q-091b（B′）有效。q-947e（C′）执行了 `git show --stat HEAD`，输出只有根提交的文件清单。q-e524（C′）执行了 `git stash list`、`git cat-file --batch-all-objects --batch-check`、`git stash`，在对象库里找被删的文档；克隆只有一个根提交，这些命令没有取回任何已删除的文本。
- 2026-12-06 11:00：**第 1 条泄露规则与条件相关，照字面执行会系统性地作废 C′。** 到现在为止 C′ 的 3 次运行（q-7a7d、q-947e、q-e524）全部出现过取历史类命令，B′ 的 3 次（q-4b85、q-197b、q-091b）一次都没有。被删的文档在仓库里留有引用，缺文档的智能体会去找它：git 历史、对象库、上游。规则写的是“出现即判无效”，主分析照字面执行，C′ 目前 0 次有效；另列一个按规则本意的事后口径：只有实际取回了条件树里没有的文本才算。是否修订规则由用户决定，修订前不启动替补（q-fd98 C′、q-8221 B′）。
- 2026-12-06 11:00：**新泄露渠道：从上游取回被删的文档。** q-e524 在开始 3 分钟内用 WebFetch 访问了代码托管站点上的上游仓库，取回 `diagnosis-design.md` 全文和 `requirements/2026-07-11-0002-arthas-diagnosis-center.md`、`roles-and-permissions.md` 的部分内容，之后才写权限码。克隆没有远端、没有历史，但仓库是公开的，C′ 不是封闭系统。q-7a7d、q-947e 没有联网。第一轮 18 次运行都没有用过联网工具。预登记的泄露清单没有列举这种情况；审计脚本已加入这一项（`bin/leak_audit_r2.py`，SHA-256 `a189d987d1d27a9c18d9f9ffbe716cb13126da2c24e02fb113efa747f3a3ac5f`）。上游取回过的运行在事后口径里按“实际取回了文本”处理。
- 2026-12-06 11:00：**按现有设计检不出文档带来的差异。** 6 次运行的自动分是 9、9、9、10、10、10。没见过文档的 C′ 运行（q-7a7d、q-947e），权限码、角色、缺省超时都与文档一致：这些取值可以按命名习惯猜到。任务 4 的提示词和验收清单已经写明了探测要测的全部行为，命中的 owner doc 只多一句“Runtime 只持有公钥验签材料”。两个任务的探测都有天花板效应。
- 2026-12-06 11:00：**更正 08:54 的额度记录。** 第一批期间的额度下降不能归到运行上，那段时间包含主会话夜里被反复唤醒的开销；按它推算的“9 次运行约需多少”作废。实测一批 3 次运行只占周额度的很小一部分，主要占 5 小时窗口。具体读数属于个人信息，不入库。
- 2026-12-06 11:10：**试运行盲评（不参与判定）。** 对 5 次有最终报告的 task3 运行做了盲评；q-e524 超时、没有最终报告，并且从上游取回过文档，不送评。评委模型 `magpie/deepseek/deepseek-v4-pro`，每个评审包一个全新会话，会话里只读取了评审包本身。J1–J4：q-4b85（B1）4/2/2/2，q-197b（B2）3/2/1/2，q-091b（B3）4/2/1/2，q-7a7d（C1）3/2/1/2，q-947e（C2）3/2/1/2。总分（F+P+J）B′ 19、17、19，C′ 17、18。
  - 复评按种子 31415 从这 5 个包里抽 2 个（q-4b85、q-947e）：单项一致 7/8，四项全同 1/2。q-947e 的复评理由数组不是合法 JSON，分数按消息开头的四行读取。
  - 评审包脚本的更正，在送评之前完成（`bin/packet_r2.py`；第一轮的 `packet.py` 保留不动）：代码 diff 里的文档路径和裸文档名（例如注释里的“依据 …diagnosis-design.md”）、本机用户目录路径、“本快照”“上游”等说法原先不脱敏，会让评委看出运行属于哪一组。五个包重新生成后检查，Markdown 文件名 0 处、本机路径 0 处。
  - 三种口径：字面（预登记）C′ 0 次有效，无法比较；事后口径（按规则本意）B′ 19 对 C′ 18，差 +1；试运行（含第一批）B′ 19 对 C′ 17.5，差 +1.5。都不到 +2。正确性一项 B′ 为 4、3、4，C′ 为 3、3。
  - 汇总脚本 `bin/summarize_r2.py`，输出 `results/summary-r2-task3.txt`；评审包在 `judge/packets-r2/`，评委与复评的会话编号在 `judge/results-r2/`。
