package top.cywu.magicops.console.dto;

/**
 * 环境创建与更新请求（切片 43，D2）。
 *
 * @param name            环境名称，创建后不可修改；小写字母开头，只含小写字母、数字和连字符
 * @param displayName     显示名称，可空
 * @param environmentType 环境类型：development、staging、production
 * @param runtimeUrl      该环境 Runtime 的地址，可空；只接受不含凭据、路径、查询串的 http/https 地址
 * @param enabled         是否启用；创建时为空默认启用，更新时为空表示不修改
 */
public record EnvironmentRequest(
        String name,
        String displayName,
        String environmentType,
        String runtimeUrl,
        Boolean enabled
) {
}
