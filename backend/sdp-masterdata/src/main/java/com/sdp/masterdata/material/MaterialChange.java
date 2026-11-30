package com.sdp.masterdata.material;

import java.util.List;

/**
 * 材质牌号的一个改动。交给 {@link MaterialChangeService} 校验和生效。
 */
public sealed interface MaterialChange {

    /**
     * 新增一个牌号，一建好就是启用的。
     *
     * @param code        标准牌号
     * @param steelFamily 钢种（归并）；可以为 null
     * @param standard    执行标准；可以为 null
     * @param gbGrade     国标的对照牌号；可以为 null
     * @param astmGrade   美标的对照牌号；可以为 null
     * @param jisGrade    日标的对照牌号；可以为 null
     * @param enGrade     欧标的对照牌号；可以为 null
     * @param aliases     别名；可以为空
     */
    record CreateGrade(String code, String steelFamily, String standard, String gbGrade, String astmGrade,
                       String jisGrade, String enGrade, List<String> aliases) implements MaterialChange {

        public CreateGrade {
            aliases = aliases == null ? List.of() : List.copyOf(aliases);
        }
    }

    /**
     * 修改一个牌号：给出改完以后的样子（为 null 的一项就是改成空）。标准牌号不能改；别名用 {@link SaveGradeAliases}。
     *
     * @param status 改完以后是启用还是停用，不能为 null
     */
    record UpdateGrade(long gradeId, String steelFamily, String standard, String gbGrade, String astmGrade,
                       String jisGrade, String enGrade, MaterialStatus status) implements MaterialChange {
    }

    /**
     * 保存一个牌号的别名：给出的是完整的一组，现有的别名里不在这一组里的会被去掉。
     */
    record SaveGradeAliases(long gradeId, List<String> aliases) implements MaterialChange {

        public SaveGradeAliases {
            aliases = aliases == null ? List.of() : List.copyOf(aliases);
        }
    }
}
