package com.sdp.testsupport.it.persistence.biz;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/** 测试用：放在 persistence.biz 包里的 Mapper，应当连到业务库。 */
@Mapper
public interface ItBizMapper {

    @Select("SELECT DATABASE()")
    String currentDatabase();

    /** 语句写在 resources/mapper/biz/ItBizMapper.xml 里。 */
    String currentUser();
}
