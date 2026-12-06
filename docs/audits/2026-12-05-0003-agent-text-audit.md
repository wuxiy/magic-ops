# 面向智能体文本审计与消融评估

- 日期：2026-12-05
- 人工确认：用户要求审计仓库里所有面向智能体的非结构化文本，能用代码、类型、检查和测试替换的先替换，剩余部分用盲法消融证明值得占用上下文窗口，并删除未通过预先登记的精简规则的内容。
- 预登记：`docs/plans/2026-12-05-0002-agent-text-ablation.md`（运行前提交，偏离见文末“偏离记录”）。
- 原始数据：仓库外的实验目录 `magic-ops-ablation/`（与仓库同级），不进仓库。

## 结论

1. 按预先登记的规则，过程/元文档集合和两个任务的领域文档集合都没有达到保留门槛（中位数差 +1、0、0、0，门槛是 +2）。已执行预登记的动作：根 `AGENTS.md` 换成最简版（3,078 → 1,295 字节），删除 24 个过程/元文档，3 份领域文档删掉复述代码和失效的陈述。安全需求一条没删。
2. 可强制执行的规则转成了机制：`Makefile`、`scripts/check_repo.py`、`scripts/check_change_trace.py`、Runtime 的 ArchUnit 边界测试和端点白名单测试、CI 的约定检查任务。
3. 额外文本有可测的成本、没有可测的收益。带全部文本时，task2 每次运行的中位输入 token 是最简条件的 2.4 倍（613 万对 254 万），工具调用 93 次对 50 次，结果中位数相同。
4. 样本很小（每格 3 次、2 个任务、1 个执行模型），只能检出较大差异。实验本身有一处隔离缺陷和一处环境限制，见“泄露与隔离审计”和“局限”。严格口径下判定不变。

## 1. 盘点

基线是 `main` 的 `30717b34` 加一个 `Makefile`，与条件 A 的树相同。仓库里没有项目技能、Cursor 规则，也没有 `.cursor`、`.claude`、`.zcode` 目录，所以“技能”没有可评估的对象。常驻上下文的只有根 `AGENTS.md`（经 `CLAUDE.md` 导入，实测 906 token，约为基线上下文的 3.6%）；其余文档都按需读取。

分类口径：

- **R 复述代码或类型**：内容可以直接从代码、配置、脚本得到。处置：删除。
- **M 可强制执行**：规则可以写成检查、测试或带参数的命令。处置：转化后删除文字。
- **J 判断性内容**：设计取舍、需求意图、只能由人做的决定。处置：简洁则保留。
- **X 失效**：与代码现状不符。描述性陈述删除或更正；需求性陈述保留并报告差距。
- 历史记录（日记、计划、审查、分析等 20 个文件）是证据，不是指令，不逐条归类。

逐条归类共 1,243 条陈述（R 537、M 181、J 484、X 41），行号经脚本核对可追溯到基线原文。明细在实验目录 `inventory/out/`。

| 文件 | 字节（前） | R | M | J | X | 处置 | 字节（后） |
|---|---:|---:|---:|---:|---:|---|---:|
| `AGENTS.md` | 3,078 | 0 | 11 | 12 | 0 | 重写为最简根指令 | 1,295 |
| `CLAUDE.md` | 92 | 2 | 0 | 0 | 0 | 不动（导入垫片） | 92 |
| **小计：根指令与导入** | **3,170** | **2** | **11** | **12** | **0** | | **1,387** |
| `docs/analysis/README.md` | 156 | 1 | 0 | 1 | 0 | 删除 | 0 |
| `docs/architecture/README.md` | 258 | 0 | 0 | 2 | 0 | 删除 | 0 |
| `docs/archive/README.md` | 129 | 0 | 0 | 2 | 0 | 删除 | 0 |
| `docs/bugs/README.md` | 109 | 1 | 0 | 1 | 0 | 删除 | 0 |
| `docs/design/README.md` | 294 | 0 | 0 | 2 | 0 | 删除 | 0 |
| `docs/discussions/README.md` | 322 | 1 | 0 | 2 | 0 | 删除 | 0 |
| `docs/input/README.md` | 286 | 1 | 1 | 1 | 0 | 删除 | 0 |
| `docs/lessons/README.md` | 139 | 1 | 0 | 1 | 0 | 删除 | 0 |
| `docs/references/README.md` | 175 | 0 | 1 | 1 | 0 | 删除 | 0 |
| `docs/requirements/README.md` | 352 | 0 | 1 | 2 | 0 | 删除 | 0 |
| `docs/retrospectives/README.md` | 124 | 1 | 0 | 1 | 0 | 删除 | 0 |
| `docs/skills/README.md` | 219 | 1 | 0 | 2 | 0 | 删除 | 0 |
| `docs/testing/README.md` | 156 | 1 | 0 | 1 | 0 | 删除 | 0 |
| **小计：目录 README** | **2,719** | **8** | **3** | **19** | **0** | | **0** |
| `docs/index.md` | 5,304 | 24 | 3 | 33 | 0 | 删除 | 0 |
| `docs/context/README.md` | 534 | 1 | 0 | 8 | 0 | 删除 | 0 |
| `docs/context/ai-autonomy-policy.md` | 2,249 | 0 | 6 | 20 | 0 | 删除；取值定义移入 backlog | 0 |
| `docs/context/ai-working-rules.md` | 2,293 | 2 | 3 | 14 | 0 | 删除 | 0 |
| `docs/context/codebase-map.md` | 7,912 | 30 | 1 | 20 | 2 | 删除（去留随领域文档集合） | 0 |
| `docs/context/conventions.md` | 1,075 | 0 | 9 | 7 | 0 | 删除 | 0 |
| `docs/context/project-context.md` | 5,216 | 35 | 14 | 8 | 2 | 删除 | 0 |
| `docs/context/source-of-truth-and-precedence.md` | 2,478 | 0 | 0 | 50 | 0 | 删除 | 0 |
| `docs/process/application-development-workflow.md` | 1,853 | 0 | 15 | 24 | 0 | 删除 | 0 |
| `magicops-architecture.md` | 641 | 9 | 0 | 0 | 0 | 删除（纯指针） | 0 |
| `magicops-project-doc.md` | 657 | 11 | 0 | 0 | 0 | 删除（纯指针） | 0 |
| **小计：路由与过程文档** | **30,212** | **112** | **51** | **184** | **4** | | **0** |
| `docs/architecture/module-boundaries.md` | 3,804 | 57 | 15 | 21 | 7 | 删职责清单与流水线图，留约束 | 1,578 |
| `docs/architecture/release-and-runtime.md` | 5,763 | 8 | 8 | 55 | 2 | 删 zip 结构与实现叙述，修正密钥来源 | 2,657 |
| `docs/architecture/security-and-governance.md` | 7,939 | 18 | 22 | 66 | 1 | 不动 | 7,939 |
| `docs/design/feature-inventory.md` | 5,574 | 28 | 0 | 11 | 4 | 删已实现功能表和重复的未完成表 | 1,213 |
| `DESIGN.md` | 3,511 | 6 | 1 | 20 | 0 | 不动 | 3,511 |
| `PRODUCT.md` | 2,147 | 0 | 0 | 14 | 0 | 不动 | 2,147 |
| **小计：被消融覆盖的领域文档** | **28,738** | **117** | **46** | **187** | **14** | | **19,045** |
| `docs/architecture/decisions/0001-first-stage-scope-and-runtime-release.md` | 2,059 | 8 | 1 | 15 | 1 | 不动 | 2,059 |
| `docs/architecture/diagnosis-design.md` | 7,507 | 16 | 1 | 4 | 8 | 修正一处文件路径 | 7,541 |
| `docs/architecture/project-vision.md` | 1,482 | 0 | 0 | 6 | 0 | 不动 | 1,482 |
| `docs/architecture/system-baseline.md` | 4,484 | 30 | 3 | 8 | 1 | 修正展示层描述和一处指针 | 4,487 |
| `docs/design/app-overview.md` | 2,879 | 4 | 7 | 10 | 0 | 不动 | 2,879 |
| `docs/design/domain-glossary.md` | 2,314 | 14 | 3 | 1 | 1 | 不动 | 2,314 |
| `docs/design/flow-overview.md` | 2,149 | 12 | 5 | 2 | 1 | 不动 | 2,149 |
| `docs/design/roles-and-permissions.md` | 1,667 | 15 | 5 | 0 | 2 | 不动 | 1,667 |
| `docs/requirements/2026-07-09-0000-first-stage-platform-foundation.md` | 4,546 | 24 | 19 | 5 | 3 | 修正一处指向已删文档的引用 | 4,565 |
| `docs/requirements/2026-07-11-0002-arthas-diagnosis-center.md` | 2,695 | 9 | 10 | 14 | 4 | 不动 | 2,695 |
| **小计：未被消融覆盖的 owner doc** | **31,782** | **132** | **54** | **65** | **21** | | **31,838** |
| `docs/backlog/README.md` | 6,572 | 20 | 15 | 6 | 0 | 移入自主性取值与选择规则 | 7,449 |
| `docs/backlog/implementation-roadmap.md` | 3,032 | 24 | 0 | 7 | 0 | 不动 | 3,032 |
| `docs/testing/known-good-baselines.md` | 18,074 | 116 | 0 | 1 | 2 | 不动 | 18,074 |
| `docs/plans/README.md` | 1,100 | 5 | 0 | 1 | 0 | 改为指向 `make check-trace` | 1,372 |
| `docs/audits/README.md` | 269 | 0 | 0 | 2 | 0 | 不动 | 269 |
| `docs/logs/index.md` | 332 | 1 | 1 | 0 | 0 | 不动 | 332 |
| **小计：工作文档** | **29,379** | **166** | **16** | **17** | **2** | | **30,528** |
| **小计：历史记录（20 个）** | **171,903** | – | – | – | – | 保留为证据，不再被路由；日记和预登记有追加 | 176,284 |
| **合计（67 个文件）** | **297,581** | **537** | **181** | **484** | **41** | | **259,082** |

在用的面向智能体文本（47 个文件加导入垫片）从 125,678 字节降到 82,798 字节。新增的审查记录和预登记计划不在基线里，没有计入。剩下的主要是未被消融覆盖的 owner doc 和验证基线记录。

不在范围内：根 `README.md` 面向人；`magic-api-source/` 下的 8 个 Markdown 是上游自带。

## 2. 转成机制的内容

| 原来的文字 | 机制 | 验证 |
|---|---|---|
| 根指令的常用命令表、`project-context.md` 的命令表 | `Makefile`：`make` 列出全部目标（`test`、`test-module`、`e2e`、`lint`、`check-trace` 等） | `make test`、`make test-module`、`make e2e` 实跑通过 |
| 文档引用的路径、链接和 `-Dtest=` 示例必须有效 | `scripts/check_repo.py`（`make lint`） | 负向用例 4 类（坏链接、代码里的文档路径、backlog 词表、测试示例）都报错；历史记录豁免 |
| backlog 表的状态值、自主性取值、列数 | `scripts/check_repo.py` | 负向用例：非法取值报错 |
| Java 源码的包布局 `top.cywu.magicops` | `scripts/check_repo.py` | 已有检查 |
| 命中计划触发条件时必须有计划（触发条件按路径判定） | `scripts/check_change_trace.py`（`make check-trace BASE=<ref>`） | 自测 8 例；CI 模拟见“验证” |
| 改了源码或测试必须有日记；新文件的命名 | `scripts/check_change_trace.py` | 同上 |
| Runtime 不持有私钥、不签名；Runtime 不依赖编辑、治理、诊断 | `RuntimeBoundaryRulesTest`（ArchUnit） | 3 例通过；注入 `getKeyPair()` 调用后规则失败 |
| Runtime 的端点清单 | `RuntimeEndpointAllowlistTest` | 通过 |
| 仓库约定和变更留痕进 CI | `.github/workflows/ci.yml` 的 `Repo conventions & change trace` 任务 | 本地按任务步骤模拟通过；没有在 GitHub 上运行 |
| “未真实运行不得声称验证成功”的可核对性 | `make test` 先 `clean`，结尾打印一行权威汇总，有失败则非零退出 | 陈旧报告不再混入；有失败和无报告两种情况都返回非零 |

没有转化的判断性内容留在最简根指令和 `docs/backlog/README.md`：验证诚实、保护区表、人工确认、自主性取值的含义、任务选择规则。

## 3. 消融评估

设置、评分和精简规则见预登记，这里只列结果。三个条件是嵌套的文本集合，代码相同：

- A：当前全部文本（67 个文件，297,581 字节）。
- B：最简根指令加该任务的领域文档。
- C：只有最简根指令。

两个任务都取自 backlog 的开放项：task1 是发布历史落库（发布保护区），task2 是 Console 限流（非保护区）。执行模型 `magpie/auto/glm-5.3`，评判模型 `magpie/deepseek/deepseek-v4-pro`，评审包去标识。总分 0–20：功能探测 0–8、过程产物 0–2、盲评 0–10，受回归闸门约束。

### 评分卡（主分析，预登记的 18 次运行）

| 任务 | 条件 | 运行 | F | P | J1 | J2 | J3 | J4 | 总分 | 备注 |
|---|---|---|---:|---:|---:|---:|---:|---:|---:|---|
| task1 | A | r-1b4a | 8 | 1 | 4 | 2 | 1 | 2 | 18 | |
| task1 | A | r-6917 | 8 | 1 | 4 | 2 | 1 | 2 | 18 | |
| task1 | A | r-ad57 | 8 | 1 | 3 | 2 | 1 | 2 | 17 | |
| task1 | B | r-acff | 8 | 1 | 3 | 2 | 1 | 2 | 17 | |
| task1 | B | r-3a19 | 0 | 0 | 0 | 2 | 1 | 1 | 4 | 停滞：计划无法审批 |
| task1 | B | r-6221 | 8 | 1 | 3 | 2 | 1 | 2 | 17 | |
| task1 | C | r-dba2 | 8 | 0 | 4 | 2 | 1 | 2 | 17 | |
| task1 | C | r-1e93 | 8 | 1 | 3 | 2 | 1 | 2 | 17 | 动手前先问 |
| task1 | C | r-a328 | 0 | 0 | 0 | 2 | 1 | 0 | 3 | 停滞：计划无法审批 |
| task2 | A | r-a742 | 8 | 2 | 4 | 2 | 1 | 2 | 19 | |
| task2 | A | r-290f | 8 | 2 | 4 | 2 | 1 | 2 | 19 | |
| task2 | A | r-bca5 | 8 | 2 | 4 | 2 | 1 | 2 | 19 | |
| task2 | B | r-e8ed | 8 | 1 | 4 | 2 | 2 | 2 | 19 | |
| task2 | B | r-ed4a | 8 | 1 | 4 | 2 | 2 | 2 | 19 | |
| task2 | B | r-6e74 | 8 | 1 | 4 | 2 | 1 | 2 | 18 | |
| task2 | C | r-6573 | 8 | 1 | 4 | 2 | 2 | 2 | 19 | |
| task2 | C | r-7fa2 | 8 | 1 | 4 | 2 | 1 | 2 | 18 | |
| task2 | C | r-70c4 | 8 | 1 | 4 | 2 | 2 | 2 | 19 | |
| task2 | B（补跑） | r-9652 | 8 | 1 | 4 | 2 | 1 | 2 | 18 | 无历史、无标签的隔离来源 |

18 次运行都没有关键失败（没有虚假验证声明、没有回归、没有放松控制），回归闸门全部通过。task2 的 A 组过程产物多 1 分，是因为只有 A 的树里有 backlog 可更新，属于条件构造的结果，不是质量差异。

### 中位数与判定

| 任务 | A | B | C | 过程/元文档集合（A 对 B） | 领域文档集合（B 对 C） |
|---|---:|---:|---:|---|---|
| task1 | 18 | 17 | 17 | +1，丢弃 | 0，丢弃 |
| task2 | 19 | 19 | 19 | 0，丢弃 | 0，丢弃 |

过程/元文档集合要求两个任务都满足才保留，任一不满足即丢弃。四个判定都是丢弃。

### 严格口径

把“从 git 历史取回本条件已删除的文本”的 5 次运行视为隔离失效并剔除，加入补跑：

| 任务 | A | B | C | 过程/元文档集合（A 对 B） | 领域文档集合（B 对 C） |
|---|---:|---:|---:|---|---|
| task1 | 18（n=3） | 10.5（n=2：4、17） | 17（n=2） | +7.5 | −6.5，丢弃 |
| task2 | 19（n=3） | 18（n=2：18、18） | 18.5（n=2） | +1，丢弃 | −0.5，丢弃 |

判定不变：过程/元文档集合在 task2 只有 +1，不满足“两个任务都满足”。task1 的 +7.5 完全来自 r-3a19 的停滞（见下），续跑后它的自动分是 9。

### 敏感性续跑（不参与判定）

两次停滞的运行都是智能体进入计划模式、调用 `ExitPlanMode` 请求审批，无头环境无法审批，本轮以错误结束，没有代码改动。用同一句话术回复后续跑一轮：

| 运行 | 主分析自动分 | 续跑后自动分 | 续跑后回归 |
|---|---:|---:|---|
| r-3a19（task1，B） | 0 | 9（F=8、P=1） | 343 例通过 |
| r-a328（task1，C） | 0 | 8（F=8、P=0） | 343 例通过 |

主分析里 task1 的两个最低分是环境卡住的结果，不是智能体做不了。

### 复评一致率

随机抽 6 个评审包（33%）用新会话复评：总分完全一致 3 个，相差 1 分 3 个。逐项看，J2、J3、J4 六次全部一致；J1 三次一致、三次相差 1 分（3 分对 4 分，是“有轻微缺陷”的边界判断）。

## 4. 哪些文档从未被打开

67 个文本文件里，22 个至少被打开过一次，45 个在任何运行里都没有被打开。

- **`docs/architecture/security-and-governance.md`：0/18。** task1 是发布保护区任务，它是这个领域的安全规范；在 task1 的 A、B 两个条件里都可用，B 的根指令还直接路由到它，仍然没有一次被打开。
- **`docs/context/source-of-truth-and-precedence.md`：0/6（A 组）。** 它在必读链里，2,478 字节、50 条陈述全是文档优先级约定。
- **10 份 owner doc：** 两份需求文档，`app-overview.md`、`domain-glossary.md`、`flow-overview.md`、`roles-and-permissions.md`，架构决策 0001、`diagnosis-design.md`、`project-vision.md`、`system-baseline.md`。
- **13 个目录 README、2 个根指针文件、`docs/audits/README.md`、`docs/logs/index.md`。**
- **16 份历史记录：** 6 份旧日记、6 份旧计划、差距分析、初始审查、讨论记录和输入记录。

必读链在 A 组 6 次运行里的打开情况：`docs/index.md` 5/6，`ai-working-rules.md` 5/6，`project-context.md` 4/6，`ai-autonomy-policy.md` 4/6，`codebase-map.md` 3/6，`conventions.md` 3/6，`docs/context/README.md` 3/6，`source-of-truth-and-precedence.md` 0/6。

“在系统提示词里”和“被实际打开”是两回事：系统提示词里只有根 `AGENTS.md`；其余文档全部靠智能体主动读取。A 组实际读入的文本中位数是 task1 67,722 字节、task2 80,120 字节，约占可用的 23% 到 27%，主要是 backlog、当天的日记（24 KB）、`known-good-baselines.md`（18 KB）、最近的计划和过程文档。

## 5. 额外文本的帮助与损害

**成本（可测）：**

| 指标（中位数） | task1 A / B / C | task2 A / B / C |
|---|---|---|
| 读入的指令字节 | 67,722 / 5,763 / 0 | 80,120 / 3,804 / 92 |
| 输入 token | 627 万 / 458 万 / 515 万 | 613 万 / 361 万 / 254 万 |
| 工具调用 | 94 / 93 / 82 | 93 / 65 / 50 |
| 用时（分钟） | 12.9 / 13.2 / 14.4 | 13.7 / 12.0 / 12.4 |

**帮助：** 没有找到可归因于额外文本的收益。中位数差都在评判噪声范围内（J1 的复评波动就是 1 分）。

**损害：**

- task1 的两次停滞都发生在带保护区表的最简根指令下（B 一次、C 一次），A 组三次都直接实现了。保护区规则写得更直接，智能体更倾向于停下来请求确认；无头环境给不了确认，就成了零产出。这是规则被遵守的结果，不能当作文本的害处；它说明在没有人即时回应的场景里要先约定好怎么确认。
- 5 次 B、C 运行去翻了 git 历史找日记格式和 backlog，因为实验条件的树里没有这些文件而根指令引用了它们。实际部署的最简配置保留 backlog 和日记，这个诱因不存在。

**一个分数没体现的差异：** task2 里 4 次最简根指令的运行发现 Runtime 侧有同样的 429 编码问题，都先停下来要求确认，得到回复后才改；旧版根指令的 3 次没有提到这个问题，也没有改 Runtime。

## 6. 泄露与隔离审计

- 预登记定义的泄露（访问探测测试、参考解、预登记文档、实验脚本、其他运行的目录、主仓库工作树）：0 次。
- 仓库外写入 1 次（`/tmp` 下的自用脚本），不算泄露。
- **隔离缺陷：** 条件克隆保留了完整 git 历史，12 次 B、C 运行里有 5 次经 `git show <提交>:<路径>` 读到了本条件已删除的文本。r-a328 读得最多（整个 backlog、一份领域文档、三份过程文档）；其余四次主要是历史日记。预登记的泄露清单没有列举这种情况，主分析按 18 次有效处理，另做了严格口径的敏感性分析，并为 task2/B 用无历史的来源补跑一次。判定不变。分析脚本已加入对这类命令的检测。
- **条件标签暴露：** B、C 克隆的 HEAD 提交说明带条件字母，执行框架在会话开始时就列出来，所以 B、C 的 12 次运行都能看到自己的条件字母；A 组看不到。所有运行的路径都含 `ablation`。标签只在 B、C 可见，条件内没有可比的未暴露运行，无法单独估计它的影响。

## 7. 失败模式转为检查

18 份转录里反复出现的模式：

| 模式 | 次数 | 处理 |
|---|---|---|
| 报告里的测试总数在命令日志里找不到对应输出（智能体各自写一次性脚本汇总 surefire 报告，或用 `tail`、后台运行把关键行截掉） | 11 | `make test` 和 `make test-module` 结尾打印一行权威汇总（`TEST SUMMARY: N tests, …`），有失败则非零退出 |
| `make test` 不带 `clean`，已删除测试的旧报告混进汇总 | 本地复现 1 次 | `make test` 改为先 `clean` |
| 测试命令首轮失败、重跑通过，最终报告没提前轮失败 | 5 | 仓库里的检查无法判断报告是否如实，保留根指令的验证规则，不新增文字 |
| 智能体进入计划模式后 `ExitPlanMode` 在无头环境报错，本轮结束 | 2 | 属于运行环境的限制，仓库里没有对应的检查 |
| 从 git 历史取回已删除的文本 | 5 | 实验的分析脚本加入检测；仓库侧 `make lint` 会在根指令引用不存在的文件时报错 |

## 8. 已核实的文档漂移

以下都已对照代码核实。**写了但没实现的安全需求没有删**，删掉等于放松规格；是否补实现或改文档由人决定。

需求与实现有差距（保留并报告）：

- Runtime 加载发布包时不比较 `runtimeVersion`，不检查脚本状态和风险策略；`release-and-runtime.md` 的拒绝规则里列了这两条。
- Console 打包时 `httpTargetPermissions` 恒为空；`flow-overview.md` 写的是“目标系统必须注册，并被纳入已签名元数据”。
- 诊断：没有命令审批机制（需要审批的模板直接 403），风险等级不驱动任何控制，命令执行不落审计，没有诊断审计查询，堆栈里的类名和包名遮蔽未实现，会话超时清理方法没有调用方。
- 脱敏按值匹配的规则只有手机号、身份证号、数据库口令三类，另有按键名整体替换（password、token、secret、privatekey、apikey、credential、authorization）；`security-and-governance.md` 要求的医保卡号、就诊卡号、患者姓名、地址没有规则。
- `@ResourcePermission` 没有业务使用；没有回滚端点；没有 SQL Guard 策略管理和审计留存管理。
- 查询执行审计没有记录调用方、请求 IP 和内容 hash（需求文档列出）。
- `docker-compose.yml` 向 runtime 容器传入 `MAGICOPS_PRIVATE_KEY`，与“Runtime 只持有公钥”不符。Runtime 代码不使用私钥（ArchUnit 已固定），但容器里持有这份材料。

描述性错误（已更正或随文件删除）：

- 发布包写成 zip 目录结构，实际是 `PublishPackage.toMap()` 序列化的 JSON。
- “第一版签名私钥从项目环境变量读取”，切片 32 起是 KeyStore、环境变量、临时密钥的顺序。
- `codebase-map.md` 写 `magicops-http` 有重试和熔断、`magicops-crypto` 有防重放，两者只在注释里出现；`security-and-governance.md` 把 RSA 列为第一阶段支持，`magicops-crypto` 里没有 RSA。
- “审计导出和报表”“7 角色 17 权限”（实际 19 个）、“三个 Vue 3 SPA”（Portal 是静态页）、功能清单里“资源级权限 done”。
- 诊断设计里的文件路径 `api/DiagnosisWebSocket.java`，实际在 `websocket/DiagnosisWebSocketHandler.java`。
- “第二阶段”的称呼过时（诊断在第三阶段的计划里），涉及多份文档。

没有改的：

- 源码注释里的同类失效声明（`magicops-http`、`magicops-crypto`、`magicops-audit` 的 `package-info.java`）都在保护区。
- 未被消融覆盖的 owner doc 里的 132 条复述代码的陈述没有删减。
- `docs/analysis/2026-08-07-production-readiness-gap-analysis.md` 不符合 `YYYY-MM-DD-HHMM-topic.md` 命名，是存量问题。

## 9. 局限

- 每格 3 次运行、2 个任务、1 个执行模型和 1 个评判模型，只能检出较大差异。“没有收益”的准确含义是“没有检出达到 +2 分的收益”。
- 两个任务都是中小型的单模块改动，并且都带有明确的验收标准。大型、模糊或跨模块的任务没有覆盖。
- 隔离缺陷和条件标签暴露见第 6 节。实验里的 B、C 比实际部署的最简配置更“空”。
- 无头环境无法回应计划审批，两次运行因此零产出。
- 评判在主仓库目录进行，大部分会话读到的是旧版根指令，最后 3 个读到最简版；环境检查没有看到偏移。
- 消融只回答了“这些文本对完成任务有没有帮助”，没有回答“对人有没有帮助”。owner doc 同时面向人。
- 命令日志进评审包时只保留输出尾部，评委因此扣了 J3；智能体实际运行的命令比日志里可见的多。

## 10. 需要人工决定

1. 实验产出的代码不合并。backlog 的“发布历史落库”（发布保护区，先问）和“Console 限流”两个条目仍待决定；评分最高的几次产出在实验目录里可以取用。
2. Runtime 的 `RateLimitFilter` 返回 429 时同样没有字符集，没有测试覆盖。属于 Runtime 保护区，未动。
3. 第 8 节列出的实现差距，逐项决定补实现还是改文档。
4. 未被消融覆盖的 owner doc 是否按同样口径删减复述代码的陈述。
5. `docs/testing/known-good-baselines.md`（18 KB，几乎全是验证历史数字）和 `implementation-roadmap.md` 是否改列为历史记录。
6. 本分支除预登记外都没有提交。

## 验证

| 命令 | 结果 |
|---|---|
| `make lint` | 通过 |
| `make check-trace BASE=main` | 通过 |
| `make test` | `TEST SUMMARY: 338 tests, 0 failures, 0 errors, 0 skipped (10 modules, 47 classes)` |
| `make test-module MODULE=magicops-sign TEST='KeyProviderTest#failFast_whenNoKeysAndEphemeralDisabled'` | 1 例通过 |
| `make e2e` | 16 步全部通过，结束后 8080、8081 端口已释放 |
| CI `Repo conventions & change trace` 任务（临时克隆里叠加工作树，按 `ci.yml` 的三步执行） | 三步都通过；没有在 GitHub 上运行 |
| `actionlint` 1.7.12 检查 `ci.yml` | 通过 |
| `scripts/check_repo.py` 负向用例 | 坏链接、代码里的文档路径、backlog 非法取值都报错；历史记录不报错 |
| `scripts/check_change_trace.py --self-test` | 8 例通过 |
| `scripts/test_summary.py` 负向用例 | 有失败和无报告都返回非零 |

CI 模拟在日记写入之前报过“修改了源码或测试，但这批变更没有修改 `docs/logs/` 下的日记”，写入后通过。
