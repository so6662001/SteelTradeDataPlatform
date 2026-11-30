package com.sdp.datagen.core;

import com.sdp.datagen.scale.ScaleProfile;
import java.util.List;
import java.util.function.Function;

/**
 * 还造不了的域：表还没建、接口契约还没定。这里只登记它要造多少行、在等哪个任务，
 * 等表做出来以后换成一个真正的 {@link DomainGenerator}。
 *
 * @param name       域的名字
 * @param title      给人看的名字
 * @param waitingFor 在等哪些任务把表或契约做出来
 * @param planner    这一档规模下要造多少行
 */
public record PlannedDomain(String name, String title, String waitingFor,
        Function<ScaleProfile, List<TablePlan>> planner) {

    public List<TablePlan> plan(ScaleProfile profile) {
        return planner.apply(profile);
    }
}
