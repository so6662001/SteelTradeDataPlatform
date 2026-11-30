package com.sdp.datagen.core;

import java.util.List;

/**
 * 一个库里造数工具落库的那一半：写入、数行数、清理。每个库一个实现，放在 persistence.库名 的包里，
 * 用这个库里本来就负责写这些表的应用账号。
 *
 * <p>数行数和清理的 SQL 要一张表一张表明明白白地写出来（表名直接写在 SQL 里），不能拿表名拼：
 * 守卫测试要看得出每条 SQL 动的是哪张表。所以新加一张表，要在对应的实现里补上它的两条 SQL。
 */
public interface GenStore {

    /**
     * 写入一批行，一次不超过 1000 行。主键或唯一键已经有的行跳过，不覆盖：
     * 重复执行不会多出行，也绝不会改到别人的数据。
     */
    void insert(TableSpec table, List<Object[]> rows);

    /** 这张表里造数工具自己造的行有多少（主键在造数的标识段里的）。 */
    long countGenerated(TableSpec table);

    /**
     * 删掉这张表里造数的行，以及挂在造数的企业、仓库名下的行（例如有人在页面上给造数企业做了一次暂停，
     * 多出来的那条状态变更事件）：主人删了，它们留着也是没头的数据。
     *
     * @param limit 这一次最多删多少行，不超过 1000
     * @return 这一次删了多少行；返回 0 就是删完了
     */
    int deleteGenerated(TableSpec table, int limit);
}
