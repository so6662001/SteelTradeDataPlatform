package com.sdp.datagen;

import com.sdp.datagen.core.DomainGenerator;
import com.sdp.datagen.core.PlannedDomain;
import com.sdp.datagen.core.TablePlan;
import com.sdp.datagen.scale.ScaleProfile;
import com.sdp.datagen.scale.ScaleTier;
import com.sdp.datagen.scale.SizeClass;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * “只算不写”的结果：一档规模下每个域、每张表要造多少行，和 performance.md 第 4 节的数差多少。
 * 只做算术，不连数据库。
 */
public final class PlanReport {

    private final ScaleProfile profile;
    private final List<DomainGenerator> generators;
    private final List<PlannedDomain> planned;

    public PlanReport(ScaleProfile profile, List<DomainGenerator> generators, List<PlannedDomain> planned) {
        this.profile = profile;
        this.generators = generators;
        this.planned = planned;
    }

    public static PlanReport of(ScaleTier tier) {
        return new PlanReport(ScaleProfile.of(tier), Domains.generators(), Domains.planned());
    }

    /** 现在就能造的行数：表已经有了的那些域加起来。 */
    public long rowsNow() {
        return generators.stream().flatMap(generator -> generator.plan(profile).stream())
                .mapToLong(TablePlan::rows).sum();
    }

    /** 还造不了的域里已经算出来的行数（上传报文按批算，不算行，不在里面；没有算的也不在里面）。 */
    public long rowsLater() {
        return planned.stream().flatMap(domain -> domain.plan(profile).stream()).filter(TablePlan::countsAsRows)
                .mapToLong(TablePlan::rows).sum();
    }

    /** 模型算出来的明细行数比第 4 节写的数多百分之几（少就是负数）。不是三档里的规模返回 0。 */
    public double detailDeviationPercent() {
        ScaleTier tier = profile.tier();
        if (tier == null) {
            return 0;
        }
        return (profile.detailRows() - tier.documentedDetailRows()) * 100.0 / tier.documentedDetailRows();
    }

    /** 给人看的文字，一行一条。 */
    public List<String> lines() {
        List<String> lines = new ArrayList<>();
        ScaleTier tier = profile.tier();
        lines.add("规模档 " + profile.name() + (tier == null ? "" : "（" + tier.purpose() + "）") + "：下游企业 "
                + number(profile.downstreamEnterprises()) + " 家（" + sizes() + "），数据池 " + number(profile.pools())
                + " 个，历史 " + profile.historyDays() + " 天");
        String documented = tier == null ? "" : "；performance.md 第 4 节写的是约 " + number(tier.documentedDetailRows())
                + " 行，差 " + String.format(Locale.ROOT, "%+.1f%%", detailDeviationPercent());
        lines.add("  明细（销售加库存）" + number(profile.detailRows()) + " 行" + documented);
        lines.add("");
        lines.add("  现在就造的（表已经有了）：");
        for (DomainGenerator generator : generators) {
            lines.add("    " + generator.title() + "（" + generator.name() + "）");
            generator.plan(profile).forEach(plan -> lines.add(line(plan)));
        }
        lines.add("    合计 " + number(rowsNow()) + " 行");
        lines.add("");
        lines.add("  还造不了的（表或接口契约还没有，只算了行数）：");
        for (PlannedDomain domain : planned) {
            lines.add("    " + domain.title() + "（" + domain.name() + "），等 " + domain.waitingFor());
            domain.plan(profile).forEach(plan -> lines.add(line(plan)));
        }
        lines.add("    合计 " + number(rowsLater()) + " 行（按批算的上传报文和没有算的不在里面）");
        return lines;
    }

    private String sizes() {
        List<String> parts = new ArrayList<>();
        for (SizeClass size : SizeClass.values()) {
            parts.add(size.label() + " " + number(profile.enterprises(size)));
        }
        return String.join("、", parts);
    }

    private static String line(TablePlan plan) {
        String rows = plan.known() ? number(plan.rows()) + " " + plan.unit() : "没有算";
        return String.format(Locale.ROOT, "      %-44s %18s    %s", plan.target(), rows, plan.basis());
    }

    static String number(long value) {
        return String.format(Locale.ROOT, "%,d", value);
    }
}
