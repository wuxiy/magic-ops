package top.cywu.magicops.audit.model;

import java.time.Instant;

/**
 * 审计事件类型。覆盖操作审计、执行审计、发布审计和审批审计。
 */
public enum AuditEventType {

    /** 脚本创建。 */
    SCRIPT_CREATED,

    /** 脚本状态变更。 */
    SCRIPT_STATUS_CHANGED,

    /** 审批提交。 */
    APPROVAL_SUBMITTED,

    /** 审批决策。 */
    APPROVAL_DECIDED,

    /** 发布包签名。 */
    PACKAGE_SIGNED,

    /** 发布包推送。 */
    PACKAGE_PUSHED,

    /** 发布包加载。 */
    PACKAGE_LOADED,

    /** 发布包拒绝（接收验签或重载验签失败，切片 33）。 */
    PACKAGE_REJECTED,

    /** 发布包下线（切片 33-d）。 */
    PACKAGE_DEACTIVATED,

    /** 脚本执行。 */
    SCRIPT_EXECUTED,

    /** 角色分配（切片 31）。 */
    ROLE_ASSIGNED,

    /** 角色回收（切片 31）。 */
    ROLE_REVOKED,

    /** 诊断命令执行（切片 42）。命令下发后写入，含命令、参数、操作人和输出摘要。 */
    DIAGNOSIS_COMMAND_EXECUTED,

    /** 诊断命令被拒绝（切片 42）。需要审批或参数不满足约束，命令没有下发。 */
    DIAGNOSIS_COMMAND_REJECTED,

    /** 访问被资源级权限拒绝（切片 51）。 */
    ACCESS_DENIED,

    /** 发布包回滚（切片 52）：重新激活上一个已签名包。 */
    PACKAGE_ROLLBACK,

    /** 审计写入失败。 */
    AUDIT_WRITE_FAILED
}
