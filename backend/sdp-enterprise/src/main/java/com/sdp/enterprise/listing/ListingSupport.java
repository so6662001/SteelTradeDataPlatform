package com.sdp.enterprise.listing;

import com.sdp.common.audit.AuditValues;
import com.sdp.common.context.CurrentUser;
import java.time.LocalDateTime;
import java.util.List;

/** 企业一侧和运营一侧的服务共用的小东西：留痕的前后值、变更记录、操作人的姓名。 */
final class ListingSupport {

    static final String OBJECT_LISTING = "LISTING";
    static final String OBJECT_DECLARATION_CHECK = "DECLARATION_CHECK";

    private static final int MAX_NAME_LENGTH = 64;
    private static final int MAX_SUMMARY_LENGTH = 1000;

    private ListingSupport() {
    }

    /** 留痕用的前后值。profile 为 null 时不带画像的内容。 */
    static AuditValues values(Listing listing, int targetCount, ListingProfile profile) {
        AuditValues.Builder values = AuditValues.builder().put("上架状态", listing.status())
                .put("上架方式", listing.mode()).put("现行画像版本", listing.profileVersion());
        if (listing.requestedMode() != null) {
            values.put("申请的上架方式", listing.requestedMode());
        }
        if (listing.mode() == ListingMode.DESIGNATED || listing.requestedMode() == ListingMode.DESIGNATED) {
            values.put("指定厂家家数", targetCount);
        }
        if (profile != null) {
            values.put("画像版本", profile.version()).put("所在地", profile.cityCode())
                    .putCodes("经营大类", profile.categoryCodes()).put("主营大类", profile.mainCategoryCode())
                    .put("数据覆盖声明", profile.coverage());
            if (profile.steelScaleBand() != null) {
                values.put("规模档（钢材）", profile.steelScaleBand());
            }
            if (profile.nonSteelBand() != null) {
                values.put("规模档（非钢材）", profile.nonSteelBand().label());
            }
        }
        return values.build();
    }

    /** 一条变更记录。 */
    static ListingChange change(long changeId, ListingChangeType type, ListingTransition transition, Listing before,
            Listing after, Integer profileVersion, String summary, LocalDateTime effectiveAt, ListingActor actorType,
            CurrentUser actor, LocalDateTime now) {
        String text = summary.length() > MAX_SUMMARY_LENGTH ? summary.substring(0, MAX_SUMMARY_LENGTH) : summary;
        return new ListingChange(after.enterpriseId(), changeId, type, transition, before.status(), after.status(),
                after.mode(), profileVersion, text, effectiveAt, actorType, actor == null ? null : actor.userId(),
                actor == null ? null : nameOf(actor), now);
    }

    /** 操作人的姓名：没有姓名用账号，再没有用用户标识。 */
    static String nameOf(CurrentUser user) {
        String name = user.userName() == null || user.userName().isBlank() ? user.account() : user.userName();
        if (name == null || name.isBlank()) {
            return Long.toString(user.userId());
        }
        return name.length() > MAX_NAME_LENGTH ? name.substring(0, MAX_NAME_LENGTH) : name;
    }

    /** “实名上架”“只对指定厂家可见（3 家）”这样的写法。 */
    static String modeText(ListingMode mode, int targetCount) {
        return mode == ListingMode.DESIGNATED ? mode.label() + "（" + targetCount + " 家）" : mode.label();
    }

    static String joined(List<String> names) {
        return String.join("、", names);
    }
}
