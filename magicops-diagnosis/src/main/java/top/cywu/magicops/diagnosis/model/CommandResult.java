package top.cywu.magicops.diagnosis.model;

/**
 * 一次诊断命令请求的结果（切片 42）。两条执行通道（REST、WebSocket）共用，
 * 各自把结果映射成 HTTP 状态或 WebSocket 文本。
 */
public sealed interface CommandResult {

    /** 命令已下发到目标 Agent，成功与否见 {@code success}。 */
    record Executed(CommandTemplate template, String resolvedCommand, String output,
                    boolean success, boolean simulated, String message) implements CommandResult {
    }

    /** 命令被策略拒绝，没有下发（需要额外审批）。 */
    record Rejected(CommandTemplate template, String resolvedCommand, String reason) implements CommandResult {
    }

    /** 请求不满足执行条件，没有下发。 */
    record Refused(Reason reason, String error) implements CommandResult {
    }

    /** 未执行的原因。 */
    enum Reason {
        SESSION_NOT_FOUND,
        SESSION_CLOSED,
        NOT_OWNER,
        TEMPLATE_NOT_FOUND,
        PARAMETER_INVALID
    }
}
