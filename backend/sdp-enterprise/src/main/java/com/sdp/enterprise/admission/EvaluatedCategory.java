package com.sdp.enterprise.admission;

/**
 * 申报的一个经营大类，加上它现在在品类里的情况。
 */
public record EvaluatedCategory(DeclaredCategory declared, CategoryAcceptance acceptance) {

    public String categoryCode() {
        return declared.categoryCode();
    }

    public boolean main() {
        return declared.main();
    }
}
