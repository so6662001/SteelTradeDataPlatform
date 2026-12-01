package com.sdp.masterdata.dict;

/**
 * 归段后上传所用的分段字典版本还有效没有。
 *
 * @param valid          有效：和现行的版本一样
 * @param currentVersion 现行的版本号
 */
public record BandVersionCheck(boolean valid, String currentVersion) {
}
