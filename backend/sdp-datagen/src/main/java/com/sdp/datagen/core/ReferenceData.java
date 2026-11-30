package com.sdp.datagen.core;

import java.util.List;

/**
 * 造数时要引用的、库里已经有的基础数据。造数工具只读它们，不造也不改。
 */
public interface ReferenceData {

    /**
     * 一个地级行政区。
     *
     * @param name         地级的名称，例如 苏州市；直辖市下面的是“市辖区”“县”
     * @param provinceName 所在省级的名称
     */
    record City(String cityCode, String provinceCode, String name, String provinceName) {

        /** 看得出是哪里的名字：“市辖区”“县”“省直辖县级行政区划”这种光看名字不知道是哪里的，前面带上省级的名称。 */
        public String label() {
            boolean vague = name.length() < 3 || name.equals("市辖区") || name.contains("直辖");
            return vague ? provinceName + name : name;
        }

        /** 省级名称加地级名称，写地址用。 */
        public String fullName() {
            return provinceName + name;
        }
    }

    /** 启用的地级行政区，按代码从小到大。标准仓库挂在它们下面。 */
    List<City> enabledCities();
}
