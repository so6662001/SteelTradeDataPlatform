package com.sdp.datagen.core;

import com.sdp.datagen.scale.ScaleProfile;
import java.util.List;

/**
 * 一个域的生成器。这是造数工具的扩展点：新的表做出来以后，照这个接口写一个生成器、登记进清单就行，
 * 步骤见 backend/README.md 的“测试数据生成器”一节。
 *
 * <p>生成器只管“算出要写的行”，不碰数据库：行交给 {@link RowSink}，分批、限速、落库、断点续造、
 * 清理都由框架做。要守的规矩：
 * <ul>
 *   <li><b>可重现</b>：一行的内容只能由档位、种子、基准日期和“第几个”决定。随机数从
 *       {@link GenContext#random()} 取，时间从 {@link GenContext#asOf()} 推，不许用当前时间、
 *       {@link java.util.Random}、雪花标识；</li>
 *   <li><b>标识自己算</b>：主键在造数工具自己的标识段里（{@link GenIds}），重复执行写的是同一批主键，
 *       已经有的行会被跳过；</li>
 *   <li><b>分单元</b>：把要造的东西分成一个个互不相干的单元（比如每 200 家企业一个单元），每个单元几千行以内。
 *       单元是断点续造和并发的粒度：造完一个记一个，断了以后只补没造完的；几个线程各造各的单元；</li>
 *   <li><b>一个单元里父表在前</b>：同一个单元的行按“被引用的表先写”的顺序交出去。</li>
 * </ul>
 */
public interface DomainGenerator {

    /** 域的名字，小写英文，例如 enterprise。写进断点文件里，定了以后不要改。 */
    String name();

    /** 给人看的名字，例如“企业”。 */
    String title();

    /** 这个域写的表，被引用的在前。清理时倒过来删。 */
    List<TableSpec> tables();

    /** 这一档规模下每张表要造多少行，顺序和 {@link #tables()} 一样。只做算术，不连数据库。 */
    List<TablePlan> plan(ScaleProfile profile);

    /** 这一次要造的东西分成多少个单元。 */
    int units(GenContext context);

    /** 造第 unit 个单元（从 0 起）的行，交给 sink。会被多个线程同时调用（各造各的单元）。 */
    void generate(GenContext context, int unit, RowSink sink);
}
