package com.sdp.masterdata.material;

import java.util.List;

/**
 * 一个牌号连同它的别名。
 *
 * @param grade   牌号
 * @param aliases 别名，按登记的先后；不含标准牌号自己
 */
public record MaterialGradeView(MaterialGrade grade, List<String> aliases) {

    public MaterialGradeView {
        aliases = List.copyOf(aliases);
    }
}
