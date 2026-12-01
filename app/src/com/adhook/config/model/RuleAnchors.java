package com.adhook.config.model;

/**
 * CustomRule 结构锚（父容器资源 ID）的跨包访问入口。
 *
 * 为什么单独放一个类：CustomRule 处于插件 ABI 闭包内，新增 public 成员会改变
 * plugin_abi_signatures.txt，需要提升 PLUGIN_ABI 并影响既有插件；这里用 ABI 闭包外的
 * 工具类访问包内字段，保持插件契约不变。
 */
public final class RuleAnchors {

    private RuleAnchors() {
    }

    public static String getParentResId(CustomRule rule) {
        return rule == null ? "" : rule.parentResIdValue();
    }

    public static void setParentResId(CustomRule rule, String value) {
        if (rule != null) rule.parentResIdValue(value);
    }
}
