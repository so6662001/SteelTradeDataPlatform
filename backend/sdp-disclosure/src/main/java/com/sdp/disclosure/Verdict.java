package com.sdp.disclosure;

/**
 * 一个格子能不能披露。只有两种结果：屏蔽不分原因，不区分是企业数不够还是占比过高（PV-06），
 * 也不带出差几家。
 */
public enum Verdict {

    /** 满足门槛，可以披露。 */
    DISCLOSABLE,

    /** 不披露。 */
    SUPPRESSED;

    public boolean disclosable() {
        return this == DISCLOSABLE;
    }
}
