package com.sdp.testsupport.guard;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 从迁移脚本里读出来的一张表的结构。只读出守卫检查用得到的部分。
 */
public final class TableDef {

    /** 一列。type 是大写的类型名，例如 BIGINT、DECIMAL、DATETIME。 */
    public record Column(String name, String type, int length, boolean autoIncrement, boolean autoRandom) {

        public boolean isTime() {
            return type.equals("DATE") || type.equals("DATETIME") || type.equals("TIMESTAMP") || type.equals("TIME");
        }
    }

    /** 一个分区：名字和上界（去掉引号的原文；MAXVALUE 也原样记下）。 */
    public record Partition(String name, String upperBound) {
    }

    private final String database;
    private final String name;
    private final String file;
    private final Map<String, Column> columns = new LinkedHashMap<>();
    private List<String> primaryKey = List.of();
    private Boolean primaryKeyClustered;
    private final Map<String, List<String>> uniqueKeys = new LinkedHashMap<>();
    private final Map<String, List<String>> indexes = new LinkedHashMap<>();
    private String partitionMethod;
    private List<String> partitionColumns = List.of();
    private final List<Partition> partitions = new ArrayList<>();
    private String charset;
    private String engine;
    private Boolean declaredBig;

    TableDef(String database, String name, String file) {
        this.database = database;
        this.name = name;
        this.file = file;
    }

    /** 哪个库：biz、audit、detail、pool。 */
    public String database() {
        return database;
    }

    public String name() {
        return name;
    }

    /** 建表语句在哪个脚本里。 */
    public String file() {
        return file;
    }

    public Map<String, Column> columns() {
        return columns;
    }

    public List<String> primaryKey() {
        return primaryKey;
    }

    /** 主键写明了 CLUSTERED 是 true，写明了 NONCLUSTERED 是 false，没写是 null。 */
    public Boolean primaryKeyClustered() {
        return primaryKeyClustered;
    }

    /** 唯一键：名字到列。不含主键。 */
    public Map<String, List<String>> uniqueKeys() {
        return uniqueKeys;
    }

    /** 普通二级索引：名字到列。 */
    public Map<String, List<String>> indexes() {
        return indexes;
    }

    /** 二级索引的个数：唯一键加普通索引。 */
    public int secondaryIndexCount() {
        return uniqueKeys.size() + indexes.size();
    }

    public boolean partitioned() {
        return partitionMethod != null;
    }

    /** 分区方式的原文（大写），例如 RANGE COLUMNS；没分区是 null。 */
    public String partitionMethod() {
        return partitionMethod;
    }

    public List<String> partitionColumns() {
        return partitionColumns;
    }

    /** 分区列（约定只有一列）；没分区是 null。 */
    public String partitionColumn() {
        return partitionColumns.isEmpty() ? null : partitionColumns.get(0);
    }

    public List<Partition> partitions() {
        return partitions;
    }

    public String charset() {
        return charset;
    }

    public String engine() {
        return engine;
    }

    /**
     * 是不是大表。明细库、审计库、数据池结果库的表默认都是大表；业务库的表默认不是；分区表一定是。
     * 建表语句前面的注释里写 sdp:big-table 或 sdp:small-table 可以改掉默认值（分区表不能声明成小表）。
     */
    public boolean big() {
        if (partitioned()) {
            return true;
        }
        if (declaredBig != null) {
            return declaredBig;
        }
        return !database.equals("biz");
    }

    void setPrimaryKey(List<String> columns, Boolean clustered) {
        this.primaryKey = List.copyOf(columns);
        this.primaryKeyClustered = clustered;
    }

    void setPartition(String method, List<String> columns) {
        this.partitionMethod = method;
        this.partitionColumns = List.copyOf(columns);
    }

    void setCharset(String charset) {
        this.charset = charset;
    }

    void setEngine(String engine) {
        this.engine = engine;
    }

    Boolean declaredBig() {
        return declaredBig;
    }

    void setDeclaredBig(Boolean declaredBig) {
        this.declaredBig = declaredBig;
    }
}
