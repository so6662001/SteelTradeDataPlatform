package com.sdp.app.biz.params;

import java.util.List;
import java.util.function.Consumer;

/**
 * “全部下游企业”是哪些。通知组件不知道，参数中心也不知道，由业务后台从企业档案里列出来。
 */
public interface DownstreamAudience {

    /**
     * 把现在在板块里的下游企业一批一批交给 consumer，每批最多 batchSize 家，一家只出现一次。
     * 走的过程中新进来的企业可能赶不上这一遍。
     */
    void forEachBatch(int batchSize, Consumer<List<Long>> consumer);
}
