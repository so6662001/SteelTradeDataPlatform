/**
 * 地区与标准仓库（T-M1-04）：行政区划字典、平台级的标准仓库和它的别名。
 *
 * <p>给别的模块用的只有两个查询入口：{@link com.sdp.masterdata.region.RegionDirectory}、
 * {@link com.sdp.masterdata.region.WarehouseDirectory}。销量、库存的地区口径按仓库所在地（已确认 D-20），
 * 落在 {@link com.sdp.masterdata.region.WarehouseDirectory#statRegionOf(long)} 这一个方法上。
 * 说明见 backend/README.md“地区与标准仓库”。
 */
package com.sdp.masterdata.region;
