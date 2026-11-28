package com.sdp.testsupport.it.persistence.audit;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/** 测试用：放在 persistence.audit 包里的 Mapper，应当连到审计库。 */
@Mapper
public interface ItAuditMapper {

    @Select("SELECT DATABASE()")
    String currentDatabase();
}
