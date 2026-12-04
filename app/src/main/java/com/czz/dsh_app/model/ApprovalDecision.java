package com.czz.dsh_app.model;

/**
 * 审批结果。当前只支持一次性授权或拒绝，没有“总是允许”。
 */
public enum ApprovalDecision {
    ALLOW_ONCE("allowed-once"),
    REJECT("rejected");

    private final String wireValue;

    ApprovalDecision(String wireValue) {
        this.wireValue = wireValue;
    }

    public String wireValue() {
        return wireValue;
    }
}
