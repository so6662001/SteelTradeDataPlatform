package com.sdp.masterdata.change;

import com.sdp.masterdata.change.MasterChangeAudience.QualifiedMill;
import com.sdp.masterdata.change.MasterChangeImpact.MillScope;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 大类变更按权限变更管理（MD-32）的规则，纯函数。
 *
 * <p>哪些算大类变更：新增大类、品名改归别的大类（拆分、合并都是它）、大类的启用和停用。
 *
 * <p>按自产品名迁移：厂家在一个资格大类里登记的自产品名被移到别的大类时，资格跟着品名走——得到去向的大类；
 * 它在原大类里还有别的自产品名（或者它的自产品名一个都没被移动）时原大类保留。
 *
 * <p>失去范围〔自行决定，待确认〕：迁移以后，厂家有一个现有的资格大类既不保留、也没有去向（大类停用了，而它的自产品名
 * 没有全部移走），或者迁移以后一个资格大类都没有了。只是看不到被移走的别家品名算范围缩小，列出来、不拦。
 */
public final class PermissionImpactRules {

    private PermissionImpactRules() {
    }

    /**
     * 评估时的品类树，只留用得到的。
     *
     * @param categoryCodeById 大类标识 → 编码
     * @param products         品名标识 → 品名
     */
    public record Shape(Map<Long, String> categoryCodeById, Map<Long, ProductAt> products) {
    }

    /** 一个品名现在在哪个大类。 */
    public record ProductAt(long productId, String name, String categoryCode) {
    }

    /**
     * 一张变更单对大类的调整。
     *
     * @param created  新增的大类编码
     * @param disabled 停用的大类编码
     * @param enabled  重新启用的大类编码
     * @param moves    品名标识 → 去向的大类编码（去向和现在一样的不算）
     */
    public record Plan(Set<String> created, Set<String> disabled, Set<String> enabled, Map<Long, String> moves) {

        /** 涉及的现有大类和去向大类。 */
        public Set<String> affectedCodes(Shape shape) {
            Set<String> codes = new TreeSet<>(disabled);
            codes.addAll(enabled);
            moves.forEach((productId, target) -> {
                codes.add(shape.products().get(productId).categoryCode());
                codes.add(target);
            });
            return codes;
        }

        /** 评估以前就有的、涉及的大类：新增的大类上不会有资格和申报。 */
        public Set<String> existingCodes(Shape shape) {
            Set<String> codes = affectedCodes(shape);
            codes.removeAll(created);
            return codes;
        }
    }

    /** 这组操作是不是大类变更。 */
    public static boolean isPermissionChange(List<ChangeOp> ops) {
        return ops.stream().anyMatch(op -> op.kind() == ChangeOpKind.CATEGORY_CREATE
                || op.kind() == ChangeOpKind.PRODUCT_MOVE
                || op.kind() == ChangeOpKind.CATEGORY_UPDATE && op.body().get("status") != null);
    }

    /** 从操作清单里读出对大类的调整。引用了不存在的大类、品名的操作这里不管，试做的时候会报错。 */
    public static Plan plan(Shape shape, List<ChangeOp> ops) {
        Set<String> created = new LinkedHashSet<>();
        Set<String> disabled = new LinkedHashSet<>();
        Set<String> enabled = new LinkedHashSet<>();
        Map<Long, String> moves = new LinkedHashMap<>();
        for (ChangeOp op : ops) {
            switch (op.kind()) {
                case CATEGORY_CREATE -> {
                    if (op.textOf("code") != null) {
                        created.add(op.textOf("code"));
                    }
                }
                case CATEGORY_UPDATE -> {
                    String code = shape.categoryCodeById().get(op.longOf("categoryId"));
                    String status = op.textOf("status");
                    if (code != null && status != null) {
                        (status.equalsIgnoreCase("ENABLED") ? enabled : disabled).add(code);
                    }
                }
                case PRODUCT_MOVE -> {
                    Long productId = op.longOf("productId");
                    String target = op.textOf(ChangeOp.TARGET_CATEGORY_CODE) != null
                            ? op.textOf(ChangeOp.TARGET_CATEGORY_CODE)
                            : shape.categoryCodeById().get(op.longOf("targetCategoryId"));
                    ProductAt product = productId == null ? null : shape.products().get(productId);
                    if (product != null && target != null && !target.equals(product.categoryCode())) {
                        moves.put(productId, target);
                    }
                }
                default -> {
                }
            }
        }
        return new Plan(created, disabled, enabled, moves);
    }

    /** 按自产品名迁移以后各厂家的范围变化。只列范围真的涉及到的厂家。 */
    public static List<MillScope> migrate(Shape shape, Plan plan, List<QualifiedMill> mills) {
        Set<String> affected = plan.affectedCodes(shape);
        List<MillScope> scopes = new ArrayList<>();
        for (QualifiedMill mill : mills) {
            Set<String> before = new TreeSet<>(mill.ownProductsByCategory().keySet());
            if (before.stream().noneMatch(affected::contains)) {
                continue;
            }
            Set<String> after = new TreeSet<>();
            Set<String> ownNames = new LinkedHashSet<>();
            List<String> notes = new ArrayList<>();
            boolean loss = false;
            for (String code : before) {
                Set<Long> own = mill.ownProductsByCategory().get(code);
                Set<String> targets = new TreeSet<>();
                boolean remaining = false;
                for (Long productId : new TreeSet<>(own)) {
                    ProductAt product = shape.products().get(productId);
                    if (product != null && affected.contains(code)) {
                        ownNames.add(product.name());
                    }
                    String target = product != null && code.equals(product.categoryCode())
                            ? plan.moves().get(productId) : null;
                    if (target == null) {
                        remaining = true;
                    } else {
                        targets.add(target);
                    }
                }
                after.addAll(targets);
                boolean keep = targets.isEmpty() || remaining;
                if (keep && plan.disabled().contains(code)) {
                    loss = true;
                    notes.add("大类 " + code + " 停用后，它在这个大类的资格没有去向");
                } else if (keep) {
                    after.add(code);
                }
                if (!targets.isEmpty()) {
                    notes.add("自产品名改归 " + String.join("、", targets) + "，资格跟着品名走"
                            + (remaining ? "，" + code + " 保留" : ""));
                } else if (keep && movedOut(shape, plan, code)) {
                    notes.add("范围缩小：" + code + " 里被移走的品名不再可见");
                }
            }
            for (String code : after) {
                if (before.contains(code) && plan.moves().containsValue(code)) {
                    notes.add("范围扩大：" + code + " 多出移入的品名");
                }
            }
            if (after.isEmpty()) {
                loss = true;
                notes.add("迁移以后一个资格大类都没有了");
            }
            scopes.add(new MillScope(mill.enterpriseId(), mill.name(), List.copyOf(ownNames), List.copyOf(before),
                    List.copyOf(after), String.join("；", new LinkedHashSet<>(notes)), loss));
        }
        return scopes;
    }

    private static boolean movedOut(Shape shape, Plan plan, String code) {
        return plan.moves().keySet().stream()
                .anyMatch(productId -> code.equals(shape.products().get(productId).categoryCode()));
    }
}
