package com.sdp.app.downstream.listing;

import com.sdp.enterprise.listing.ListingRegionLookup;
import com.sdp.masterdata.region.Region;
import com.sdp.masterdata.region.RegionDirectory;
import com.sdp.masterdata.region.RegionLevel;
import com.sdp.masterdata.region.RegionStatus;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;

/**
 * 画像里的所在地问行政区划字典（主数据的 {@link RegionDirectory}）：存不存在、是哪一级、叫什么、启用没有，
 * 都以字典为准，每次都现查。
 *
 * <p>企业模块和主数据模块互相不依赖，所以这个适配器放在应用里；业务后台和下游业务服务各有一份，内容一样。
 */
final class RegionDirectoryListingLookup implements ListingRegionLookup {

    private final ObjectProvider<RegionDirectory> directory;

    RegionDirectoryListingLookup(ObjectProvider<RegionDirectory> directory) {
        this.directory = directory;
    }

    @Override
    public Optional<RegionFacts> find(String regionCode) {
        if (!wellFormed(regionCode)) {
            return Optional.empty();
        }
        return directory.getObject().find(regionCode).map(RegionDirectoryListingLookup::of);
    }

    @Override
    public Map<String, RegionFacts> findAll(Collection<String> regionCodes) {
        Map<String, RegionFacts> found = new LinkedHashMap<>();
        if (regionCodes == null || regionCodes.isEmpty()) {
            return found;
        }
        List<String> codes = regionCodes.stream().filter(RegionDirectoryListingLookup::wellFormed).toList();
        if (!codes.isEmpty()) {
            directory.getObject().findAll(codes).forEach((code, region) -> found.put(code, of(region)));
        }
        return found;
    }

    @Override
    public List<RegionFacts> provinces() {
        return directory.getObject().upTo(RegionLevel.PROVINCE).stream().map(RegionDirectoryListingLookup::of)
                .filter(RegionFacts::enabled).toList();
    }

    @Override
    public List<RegionFacts> cities(String provinceCode) {
        if (!wellFormed(provinceCode)) {
            return List.of();
        }
        return directory.getObject().children(provinceCode).stream().map(RegionDirectoryListingLookup::of)
                .filter(region -> region.level() == Level.CITY && region.enabled()).toList();
    }

    /** 字典里的代码都是 6 位数字；不是这个样子的不去查。 */
    private static boolean wellFormed(String code) {
        return code != null && code.matches("[0-9]{6}");
    }

    private static RegionFacts of(Region region) {
        Level level = switch (region.level()) {
            case PROVINCE -> Level.PROVINCE;
            case CITY -> Level.CITY;
            default -> Level.OTHER;
        };
        return new RegionFacts(region.code(), region.name(), level, region.parentCode(),
                region.status() == RegionStatus.ENABLED);
    }
}
