package com.sdp.engine.admission;

import com.sdp.engine.admission.rule.FilterModes;
import com.sdp.engine.admission.rule.ForbiddenDimensions;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 把调用方交来的请求认成 {@link QueryShape}。认不出来的一律拒绝，不猜、不忽略：
 * 明文不提供的维度（企业、带动属性、上传粒度）、清单以外的维度、排除筛选和别的筛选方式都在这一步挡掉。
 */
public final class QueryShapeParser {

    /** 品牌只有这两个成员（PV-57）：本厂、其他品牌。具体的品牌名称不接受。 */
    public static final Set<String> BRAND_MEMBERS = Set.of("OWN", "OTHER");

    private QueryShapeParser() {
    }

    public static QueryShape parse(QueryShapeRequest request) {
        Objects.requireNonNull(request, "请求不能为空");
        Objects.requireNonNull(request.exit(), "出口不能为空");

        Set<QueryDim> seen = EnumSet.noneOf(QueryDim.class);
        List<QueryDim> rows = axes(request.rows(), seen);
        List<QueryDim> cols = axes(request.cols(), seen);

        Map<QueryDim, List<String>> filters = new EnumMap<>(QueryDim.class);
        for (QueryShapeRequest.Filter filter : request.filters()) {
            if (filter == null) {
                throw new QueryRejectedException(QueryRejectReason.FILTER_MEMBERS_INVALID);
            }
            QueryDim dim = dim(filter.dim());
            FilterModes.check(filter.mode());
            if (!dim.filterable()) {
                throw new QueryRejectedException(QueryRejectReason.DIMENSION_NOT_FILTERABLE);
            }
            if (filters.containsKey(dim)) {
                throw new QueryRejectedException(QueryRejectReason.DIMENSION_DUPLICATED);
            }
            filters.put(dim, members(dim, filter.members()));
        }

        if (request.from() == null || request.to() == null || request.from().isAfter(request.to())) {
            throw new QueryRejectedException(QueryRejectReason.TIME_RANGE_INVALID);
        }

        QueryTimeGrain grain = null;
        if (seen.contains(QueryDim.TIME)) {
            grain = QueryTimeGrain.ofCode(request.timeGrain())
                    .orElseThrow(() -> new QueryRejectedException(QueryRejectReason.TIME_GRAIN_INVALID));
        } else if (request.timeGrain() != null && QueryTimeGrain.ofCode(request.timeGrain()).isEmpty()) {
            throw new QueryRejectedException(QueryRejectReason.TIME_GRAIN_INVALID);
        }
        return new QueryShape(request.exit(), rows, cols, filters, request.from(), request.to(), grain);
    }

    private static List<QueryDim> axes(List<String> codes, Set<QueryDim> seen) {
        List<QueryDim> dims = new ArrayList<>();
        for (String code : codes) {
            QueryDim dim = dim(code);
            if (!seen.add(dim)) {
                throw new QueryRejectedException(QueryRejectReason.DIMENSION_DUPLICATED);
            }
            dims.add(dim);
        }
        return dims;
    }

    private static QueryDim dim(String code) {
        ForbiddenDimensions.reasonFor(code).ifPresent(reason -> {
            throw new QueryRejectedException(reason);
        });
        return QueryDim.ofCode(code)
                .orElseThrow(() -> new QueryRejectedException(QueryRejectReason.UNKNOWN_DIMENSION));
    }

    private static List<String> members(QueryDim dim, List<String> raw) {
        if (raw.isEmpty()) {
            throw new QueryRejectedException(QueryRejectReason.FILTER_MEMBERS_INVALID);
        }
        Set<String> members = new LinkedHashSet<>();
        for (String member : raw) {
            if (member == null || member.isBlank()) {
                throw new QueryRejectedException(QueryRejectReason.FILTER_MEMBERS_INVALID);
            }
            members.add(member.trim());
        }
        if (dim == QueryDim.BRAND && !BRAND_MEMBERS.containsAll(members)) {
            throw new QueryRejectedException(QueryRejectReason.BRAND_MEMBER_INVALID);
        }
        return List.copyOf(members);
    }
}
