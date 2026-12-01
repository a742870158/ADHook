package com.adhook.inspector;

import android.content.Context;
import android.os.Bundle;
import android.os.Looper;

import com.adhook.config.ConfigClient;
import com.adhook.config.ConfigProvider;
import com.adhook.config.model.CustomRule;
import com.adhook.core.AdHookLog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 宿主内规则面板的 Provider 访问边界。
 *
 * 为什么不直接放在 ConfigClient：ConfigClient 属于插件 ABI 种子类，
 * 新增 public 成员会改变 plugin_abi_signatures，需要提升 PLUGIN_ABI。
 * 面板读写放在这个非 ABI 类里，沿用相同的主线程约束与失败语义。
 *
 * 只在工作线程调用；任何失败都返回空列表/false，不抛出、不影响宿主。
 */
final class InspectorRulePanelClient {

    /** 与 ConfigProvider 投影上限保持一致（ConfigProvider 内部常量不跨包暴露）。 */
    static final int MAX_RULES = 64;

    private InspectorRulePanelClient() {
    }

    /** 读取本包 picker 规则（有界、逐条容错）。 */
    static List<CustomRule> listPickerRules(String packageName) {
        if (packageName == null || isMainThread()) return Collections.emptyList();
        Context context = ConfigClient.getContext();
        if (context == null) return Collections.emptyList();
        try {
            Bundle response = context.getContentResolver().call(
                    ConfigProvider.CONTENT_URI, ConfigProvider.METHOD_GET_PICKER_RULES, packageName, null);
            String json = response == null ? null : response.getString("json");
            return parsePickerRules(json, MAX_RULES);
        } catch (Throwable failure) {
            AdHookLog.w("[VisualInspector] listPickerRules failed: " + failure.getClass().getSimpleName());
            return Collections.emptyList();
        }
    }

    /** 启停本包 picker 规则；成功后失效缓存让规则引擎重算。 */
    static boolean setCustomRuleEnabled(String packageName, String ruleId, boolean enabled) {
        if (packageName == null || ruleId == null || isMainThread()) return false;
        Context context = ConfigClient.getContext();
        if (context == null) return false;
        try {
            Bundle extras = new Bundle();
            extras.putString("ruleId", ruleId);
            extras.putBoolean("enabled", enabled);
            Bundle response = context.getContentResolver().call(
                    ConfigProvider.CONTENT_URI, ConfigProvider.METHOD_SET_CUSTOM_RULE_ENABLED, packageName, extras);
            if (response != null && response.getBoolean("success", false)) {
                ConfigClient.invalidateCache(packageName);
                return true;
            }
        } catch (Throwable failure) {
            AdHookLog.w("[VisualInspector] setCustomRuleEnabled failed: " + failure.getClass().getSimpleName());
        }
        return false;
    }

    /** 删除本包规则（面板只传 picker 规则 id）。 */
    static boolean deleteCustomRule(String packageName, String ruleId) {
        if (packageName == null || ruleId == null || isMainThread()) return false;
        Context context = ConfigClient.getContext();
        if (context == null) return false;
        try {
            Bundle extras = new Bundle();
            extras.putString("ruleId", ruleId);
            Bundle response = context.getContentResolver().call(
                    ConfigProvider.CONTENT_URI, ConfigProvider.METHOD_DELETE_CUSTOM_RULE, packageName, extras);
            if (response != null && response.getBoolean("success", false)) {
                ConfigClient.invalidateCache(packageName);
                return true;
            }
        } catch (Throwable failure) {
            AdHookLog.w("[VisualInspector] deleteCustomRule failed: " + failure.getClass().getSimpleName());
        }
        return false;
    }

    /** 逐条容错的 JSON 数组解析；坏条目跳过，超上限截断。 */
    static List<CustomRule> parsePickerRules(String json, int maxRules) {
        List<CustomRule> rules = new ArrayList<>();
        if (json == null || json.isEmpty() || maxRules <= 0) return rules;
        try {
            JSONArray array = new JSONArray(json);
            for (int index = 0; index < array.length() && rules.size() < maxRules; index++) {
                try {
                    JSONObject item = array.optJSONObject(index);
                    if (item == null) continue;
                    Object rawId = item.opt("id");
                    if (!(rawId instanceof String) || ((String) rawId).isEmpty()) continue;
                    CustomRule rule = CustomRule.fromJson(item);
                    if (rule == null) continue;
                    boolean picker = (rule.getSource() == null
                            || CustomRule.SOURCE_PICKER.equals(rule.getSource()))
                            && (rule.getRuleNamespace() == null || rule.getRuleNamespace().isEmpty());
                    if (!picker) continue;
                    rules.add(rule);
                } catch (Throwable ignored) {
                    // 单条解析失败不影响其它规则。
                }
            }
        } catch (Throwable failure) {
            AdHookLog.w("[VisualInspector] parsePickerRules failed: " + failure.getClass().getSimpleName());
        }
        return rules;
    }

    private static boolean isMainThread() {
        Looper main = Looper.getMainLooper();
        return main != null && Looper.myLooper() == main;
    }
}
