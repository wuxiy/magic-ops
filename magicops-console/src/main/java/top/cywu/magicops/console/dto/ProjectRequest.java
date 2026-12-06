package top.cywu.magicops.console.dto;

/**
 * 项目创建与更新请求（切片 43，D2）。
 *
 * @param code        项目编码，创建后不可修改；小写字母开头，只含小写字母、数字和连字符
 * @param name        项目名称，必填
 * @param description 项目描述，可空
 * @param owner       负责人，可空
 * @param enabled     是否启用；创建时为空默认启用，更新时为空表示不修改
 */
public record ProjectRequest(
        String code,
        String name,
        String description,
        String owner,
        Boolean enabled
) {
}
