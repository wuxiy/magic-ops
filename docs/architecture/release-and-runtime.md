# 发布与 Runtime

## 决策

第一阶段发布路径是 Console 在线推送到生产 Runtime。

平台持有签名私钥。Runtime 只持有公钥验签材料。

离线包是后续交付增强能力，不是第一阶段主发布路径。

第一版 Console 与 Runtime 理论上部署在同一网段，Console 通过 REST 协议主动推送发布包到 Runtime。

签名密钥的装配顺序（KeyStore → 环境变量 → 临时密钥）见 `security-and-governance.md`；后续可迁移到 KMS、HSM、独立发布中心或受控 keystore。

Console 与 Runtime 共享同一 PostgreSQL。Console 经 Flyway 拥有生产 schema，Runtime 以 `ddl-auto=validate` 校验，不自建迁移，避免 schema 双写漂移。

## 发布包

发布包是 `PublishPackage` 序列化后的 JSON，不是 zip。

Console 在推送结果确定后写一条发布历史（`publish_packages`）：Runtime 接受为 `SUCCESS`，非 2xx 或连不上为 `FAILED`，字段一律取自已签名 manifest。历史是展示数据，不是控制点。

## Manifest 字段

第一阶段必需 manifest 字段：

- `projectCode`
- `environment`
- `packageVersion`
- `runtimeVersion`
- `publishedBy`
- `publishedAt`
- `keyId`
- `scripts`
- `metadataHash`
- `policyHash`
- `signAlg`
- `signature`

每个脚本条目必须包含：

- `scriptId`
- `path`
- `method`
- `version`
- `scenario`
- `riskLevel`
- `contentHash`
- `metadataHash`

## 签名范围

签名必须覆盖：

- 脚本内容；
- 路由映射；
- 数据源权限；
- HTTP 目标权限；
- key reference 权限；
- 风险和策略元数据；
- 环境；
- Runtime 兼容版本；
- 发布包版本；
- 发布人身份；
- 发布时间。

任何已签名组件发生变化时，Runtime 必须拒绝发布包。

发布包规范化规则：

- 签名输入不直接使用 zip 二进制；
- 签名输入由 canonical manifest、canonical metadata 和 normalized scripts bytes 组成；
- JSON 使用 UTF-8 编码；
- JSON 字段按字典序排序；
- JSON 不包含无意义空白；
- 文件路径按字典序排序；
- 脚本内容统一 LF 换行；
- hash 算法使用 SHA-256；
- 签名算法第一版使用 SHA256withRSA；
- 签名输入必须形成稳定字节序列，并由测试覆盖。

## Runtime 拒绝规则

Runtime 必须拒绝：

- 未签名发布包；
- 使用未知 key ID 签名的发布包；
- 属于其他环境的发布包；
- Runtime 版本不兼容的发布包；
- content、metadata 或 policy hash 不匹配的发布包；
- 脚本状态不在允许发布状态中的发布包；
- 缺少资源权限元数据的发布包；

加载期校验（切片 46 起）：runtimeVersion 的 major 与 Runtime 一致；每个脚本在签名 metadata 里有 APPROVED 审批凭据且风险等级合法；`datasourcePermissions`、`httpTargetPermissions`、`keyRefPermissions` 三类资源权限声明齐全。校验在验签之后执行。
- 未授权 Console 身份推送的发布包。

## 回滚与下线

回滚必须表现为一次已签名发布动作。

Runtime 不应静默从磁盘选择旧文件。它应激活上一个已签名发布包或已签名回滚包，并记录原因和操作人。

切片 52 起两端都已实现：Console `POST /api/scripts/rollback`（权限 `script:rollback`）推送指令，Runtime `POST /api/packages/rollback`（共享密钥）对上一个已签名包重新验签并激活，写 `PACKAGE_ROLLBACK` 关键审计。找不到可回滚的包返回 409。
