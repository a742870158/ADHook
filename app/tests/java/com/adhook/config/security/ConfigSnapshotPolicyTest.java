package com.adhook.config.security;

import com.adhook.config.model.CustomRule;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

/** Snapshot preflight must reject untyped or oversized parentResId anchors before any write. */
public class ConfigSnapshotPolicyTest {
    private static final String PKG = "com.snapshot.host";

    private JSONObject rule(String id) throws Exception {
        return new JSONObject().put("id", id).put("type", "text").put("targetValue", "广告")
                .put("action", "collapse").put("source", CustomRule.SOURCE_PICKER);
    }

    private JSONObject snapshot(JSONObject rule) throws Exception {
        return new JSONObject()
                .put("global_sdk", new JSONObject())
                .put("apps", new JSONObject().put(PKG, new JSONObject()
                        .put("packageName", PKG)
                        .put("customRules", new JSONArray().put(rule))));
    }

    @Test public void acceptsOptionalParentResIdWithinLengthBudget() throws Exception {
        assertTrue(ConfigSnapshotPolicy.isValid(snapshot(rule("legacy")))); // no field: old snapshots stay valid
        assertTrue(ConfigSnapshotPolicy.isValid(snapshot(rule("entry").put("parentResId", "price_container"))));
        assertTrue(ConfigSnapshotPolicy.isValid(snapshot(rule("full").put("parentResId", PKG + ":id/price_container"))));
        assertTrue(ConfigSnapshotPolicy.isValid(snapshot(rule("max").put("parentResId", "a".repeat(128)))));
    }

    @Test public void rejectsUntypedOrOversizedParentResId() throws Exception {
        assertFalse(ConfigSnapshotPolicy.isValid(snapshot(rule("number").put("parentResId", 128))));
        assertFalse(ConfigSnapshotPolicy.isValid(snapshot(rule("object").put("parentResId", new JSONObject()))));
        assertFalse(ConfigSnapshotPolicy.isValid(snapshot(rule("null").put("parentResId", JSONObject.NULL))));
        assertFalse(ConfigSnapshotPolicy.isValid(snapshot(rule("long").put("parentResId", "a".repeat(129)))));
    }
}
