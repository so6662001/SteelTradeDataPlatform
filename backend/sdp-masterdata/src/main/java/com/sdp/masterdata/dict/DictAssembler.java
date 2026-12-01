package com.sdp.masterdata.dict;

import com.sdp.masterdata.change.DictType;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 从业务库读出一种字典现行的版本号和内容。
 *
 * <p>版本号和内容在同一个事务里读：TiDB 的事务从开始那一刻起看到的是同一个快照，主数据变更生效时内容和版本号又是
 * 同一个事务提交的，所以读到的版本号和内容一定是同一版，不会出现“新版本号配旧内容”存进缓存。
 */
public class DictAssembler {

    private final DictSource source;
    private final TransactionOperations transaction;

    public DictAssembler(DictSource source, TransactionOperations transaction) {
        this.source = source;
        this.transaction = transaction;
    }

    /** 现行的版本号。只是一两次点查，不读内容。 */
    public String version(DictType type) {
        return source.version(type);
    }

    public DictContent load(DictType type) {
        return transaction.execute(status -> {
            String version = source.version(type);
            return new DictContent(type, version, DictContentBuilder.build(type, source));
        });
    }
}
