package com.sdp.masterdata.material;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.error.BizException;
import com.sdp.common.id.IdGenerator;
import com.sdp.masterdata.material.MaterialChange.CreateGrade;
import com.sdp.masterdata.material.MaterialChange.SaveGradeAliases;
import com.sdp.masterdata.material.MaterialChange.UpdateGrade;
import com.sdp.masterdata.material.MaterialChangeLogEntry.Action;
import com.sdp.masterdata.material.MaterialChangeLogEntry.ObjectType;
import com.sdp.masterdata.material.persistence.biz.JdbcMaterialChangeLogStore;
import com.sdp.masterdata.material.persistence.biz.JdbcMaterialStore;
import com.sdp.masterdata.material.persistence.biz.JdbcMaterialStore.Word;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 材质牌号与别名的改动：校验和生效（US-O12、PG-O07“材质（牌号）与别名库”）。
 *
 * <p><b>这里没有、也不要加“直接改直接生效”的页面接口。</b>PG-O07 规定全部对象的编辑流程统一为
 * “保存草稿 → 影响评估 → 填写原因和生效日期后提交 → 另一人复核 → 到生效日期生效”（MD-29，状态机 SM-25），
 * 那是主数据变更流程（T-M1-05）的事。这个类只给变更流程两个模块内的入口：
 * <ul>
 *   <li>{@link #check}：按现在的数据把规则走一遍，不改任何东西。保存草稿、提交、复核通过时都可以调；</li>
 *   <li>{@link #apply}：到生效日期时调。重新把规则走一遍（提交以后数据可能变了），然后在一个业务库事务里改数据、
 *       写变更日志；事务外面包着审计（先留痕，再动手）；提交以后发领域事件。</li>
 * </ul>
 *
 * <p>同时进行的两个变更：牌号这一行带着读出来时的版本号改（只改别名也会把版本号加 1），后到的那个改不到行；
 * 两个变更抢同一个词由词表的唯一键兜底。两种情况都报“数据已经被别的变更改过”，重新校验就能看到具体撞在哪里。
 * 写法的规则见 {@link MaterialRules}。
 *
 * <p>停用一个牌号不看它有没有被兼容性规则引用〔自行决定〕：停用以后上报的写法归不到它，
 * 带着它的兼容性规则再保存时会被拦下（品类树那边按“牌号不存在”处理），已有的规则不动。
 */
public class MaterialChangeService {

    static final String AUDIT_GRADE = "MATERIAL_GRADE";

    private final JdbcMaterialStore store;
    private final JdbcMaterialChangeLogStore changeLogs;
    private final TransactionTemplate bizTransaction;
    private final IdGenerator idGenerator;
    private final AuditLogger auditLogger;
    private final ApplicationEventPublisher events;

    public MaterialChangeService(JdbcMaterialStore store, JdbcMaterialChangeLogStore changeLogs,
            TransactionTemplate bizTransaction, IdGenerator idGenerator, AuditLogger auditLogger,
            ApplicationEventPublisher events) {
        this.store = store;
        this.changeLogs = changeLogs;
        this.bizTransaction = bizTransaction;
        this.idGenerator = idGenerator;
        this.auditLogger = auditLogger;
        this.events = events;
    }

    /**
     * 生效以后的结果。
     *
     * @param gradeId 涉及的牌号（新增的、修改的）
     */
    public record Outcome(long gradeId) {
    }

    /** 按现在的数据校验一个改动，不合规则就抛出带 {@link MaterialErrorCode} 的异常。不改任何东西。 */
    public void check(MaterialChange change) {
        plan(change);
    }

    /**
     * 让一个改动生效。操作主体要么是登录的人，要么由调用方用 {@code AuditActors.runAs} 指定（定时任务），都没有时审计会拒绝。
     */
    public Outcome apply(MaterialChange change, MaterialChangeContext context) {
        Objects.requireNonNull(context, "context");
        Plan plan = plan(change);
        AuditEvent event = AuditEvent.of(AuditAction.MASTER_DATA_CHANGE).object(AUDIT_GRADE, plan.gradeId)
                .summary(plan.summary).reason(context.reason()).refNo(context.changeRef())
                .before(plan.before).after(plan.after).build();
        auditLogger.run(event, operation -> {
            try {
                bizTransaction.executeWithoutResult(tx -> {
                    plan.writes.accept(context);
                    changeLogs.insert(new MaterialChangeLogEntry(idGenerator.nextId(), ObjectType.GRADE,
                            Long.toString(plan.gradeId), plan.gradeCode, plan.action, plan.content, context.impact(),
                            context.changeRef(), context.operatorName(), null), context.operatorId());
                });
            } catch (DuplicateKeyException e) {
                throw new BizException(MaterialErrorCode.STATE_CHANGED, MaterialErrorCode.STATE_CHANGED.message(), e);
            }
        });
        events.publishEvent(new MaterialEvent.GradeChanged(plan.gradeId, plan.gradeCode, plan.action));
        return new Outcome(plan.gradeId);
    }

    // ---------------------------------------------------------------- 一个改动要做的事

    /** 校验过的一个改动：怎么留痕、在事务里写什么、变更日志怎么写。 */
    private static final class Plan {
        private long gradeId;
        private String gradeCode;
        private String summary;
        private Action action;
        private String content;
        private AuditValues before = AuditValues.none();
        private AuditValues after = AuditValues.none();
        private Consumer<MaterialChangeContext> writes;
    }

    private Plan plan(MaterialChange change) {
        Objects.requireNonNull(change, "change");
        if (change instanceof CreateGrade c) {
            return planCreate(c);
        }
        if (change instanceof UpdateGrade c) {
            return planUpdate(c);
        }
        return planAliases((SaveGradeAliases) change);
    }

    private Plan planCreate(CreateGrade c) {
        String code = MaterialRules.gradeCode(c.code());
        List<String> aliases = MaterialRules.aliases(code, c.aliases());
        long gradeId = idGenerator.nextId();
        MaterialGrade grade = new MaterialGrade(gradeId, code, text("钢种", c.steelFamily()),
                text("执行标准", c.standard()), text("国标的对照牌号", c.gbGrade()), text("美标的对照牌号", c.astmGrade()),
                text("日标的对照牌号", c.jisGrade()), text("欧标的对照牌号", c.enGrade()), MaterialStatus.ENABLED, 0);

        List<Word> words = new ArrayList<>();
        words.add(new Word(idGenerator.nextId(), gradeId, code, MatchText.normalize(code), true));
        for (String alias : aliases) {
            words.add(new Word(idGenerator.nextId(), gradeId, alias, MatchText.normalize(alias), false));
        }
        requireFree(words, gradeId);

        Plan plan = new Plan();
        plan.gradeId = gradeId;
        plan.gradeCode = code;
        plan.summary = "新增材质牌号";
        plan.action = Action.CREATE;
        plan.after = values(grade, aliases);
        plan.content = "新增材质牌号“" + code + "”" + (grade.steelFamily() == null ? "" : "（" + grade.steelFamily() + "）")
                + (aliases.isEmpty() ? "" : "，别名：" + String.join("、", aliases));
        plan.writes = ctx -> {
            store.insertGrade(grade, ctx.operatorId());
            store.insertWords(words, ctx.operatorId());
        };
        return plan;
    }

    private Plan planUpdate(UpdateGrade c) {
        MaterialGrade current = requireGrade(c.gradeId());
        if (c.status() == null) {
            throw MaterialRules.invalid("要写明改完以后是启用还是停用");
        }
        MaterialGrade next = new MaterialGrade(current.gradeId(), current.code(), text("钢种", c.steelFamily()),
                text("执行标准", c.standard()), text("国标的对照牌号", c.gbGrade()), text("美标的对照牌号", c.astmGrade()),
                text("日标的对照牌号", c.jisGrade()), text("欧标的对照牌号", c.enGrade()), c.status(),
                current.rowVersion());
        List<String> parts = new ArrayList<>();
        diff(parts, "钢种", current.steelFamily(), next.steelFamily());
        diff(parts, "执行标准", current.standard(), next.standard());
        diff(parts, "国标", current.gbGrade(), next.gbGrade());
        diff(parts, "美标", current.astmGrade(), next.astmGrade());
        diff(parts, "日标", current.jisGrade(), next.jisGrade());
        diff(parts, "欧标", current.enGrade(), next.enGrade());
        boolean statusChanged = current.status() != next.status();
        if (statusChanged) {
            parts.add(next.enabled() ? "启用" : "停用");
        }
        if (parts.isEmpty()) {
            throw new BizException(MaterialErrorCode.NO_CHANGE);
        }
        List<String> aliases = aliasesOf(current.gradeId());

        Plan plan = new Plan();
        plan.gradeId = current.gradeId();
        plan.gradeCode = current.code();
        // 只动了状态的记成启用、停用，别的记成修改
        plan.action = statusChanged && parts.size() == 1 ? (next.enabled() ? Action.ENABLE : Action.DISABLE)
                : Action.UPDATE;
        plan.summary = switch (plan.action) {
            case ENABLE -> "启用材质牌号";
            case DISABLE -> "停用材质牌号";
            default -> "修改材质牌号";
        };
        plan.before = values(current, aliases);
        plan.after = values(next, aliases);
        plan.content = current.code() + "：" + String.join("；", parts);
        plan.writes = ctx -> {
            if (!store.updateGrade(next, current.rowVersion(), ctx.operatorId())) {
                throw new BizException(MaterialErrorCode.STATE_CHANGED);
            }
        };
        return plan;
    }

    private Plan planAliases(SaveGradeAliases c) {
        MaterialGrade current = requireGrade(c.gradeId());
        List<String> wanted = MaterialRules.aliases(current.code(), c.aliases());

        // 现有的别名，按原样记：只改了大小写、全半角的也算换了一个别名
        Map<String, Word> existing = new LinkedHashMap<>();
        for (Word word : store.wordsOf(List.of(current.gradeId()))) {
            if (!word.name()) {
                existing.put(word.text(), word);
            }
        }
        List<Word> added = new ArrayList<>();
        for (String alias : wanted) {
            if (!existing.containsKey(alias)) {
                added.add(new Word(idGenerator.nextId(), current.gradeId(), alias, MatchText.normalize(alias), false));
            }
        }
        List<Word> removed = existing.values().stream().filter(word -> !wanted.contains(word.text())).toList();
        if (added.isEmpty() && removed.isEmpty()) {
            throw new BizException(MaterialErrorCode.NO_CHANGE);
        }
        requireFree(added, current.gradeId());

        List<String> parts = new ArrayList<>();
        if (!added.isEmpty()) {
            parts.add("加了 " + String.join("、", added.stream().map(Word::text).toList()));
        }
        if (!removed.isEmpty()) {
            parts.add("去掉了 " + String.join("、", removed.stream().map(Word::text).toList()));
        }
        Plan plan = new Plan();
        plan.gradeId = current.gradeId();
        plan.gradeCode = current.code();
        plan.action = Action.ALIAS;
        plan.summary = "保存材质牌号的别名";
        plan.before = values(current, List.copyOf(existing.keySet()));
        plan.after = values(current, wanted);
        plan.content = current.code() + " 的别名：" + String.join("；", parts);
        plan.writes = ctx -> {
            if (!store.touchGrade(current.gradeId(), current.rowVersion(), ctx.operatorId())) {
                throw new BizException(MaterialErrorCode.STATE_CHANGED);
            }
            // 先删后加：只改了大小写的别名，新旧两行归一以后是同一个词
            if (!removed.isEmpty()) {
                store.deleteWords(removed.stream().map(Word::aliasId).toList());
            }
            if (!added.isEmpty()) {
                store.insertWords(added, ctx.operatorId());
            }
        };
        return plan;
    }

    // ---------------------------------------------------------------- 公共

    private MaterialGrade requireGrade(long gradeId) {
        return store.findGrade(gradeId).orElseThrow(() -> new BizException(MaterialErrorCode.GRADE_NOT_FOUND));
    }

    private List<String> aliasesOf(long gradeId) {
        return store.wordsOf(List.of(gradeId)).stream().filter(word -> !word.name()).map(Word::text).toList();
    }

    /**
     * 要加的词都还没有被别的牌号占着。停用的牌号的词也占着。
     *
     * @param ownGradeId 这些词要归到的牌号：它自己已有的词不算撞（去掉又加回来、只改大小写）
     */
    private void requireFree(List<Word> words, long ownGradeId) {
        if (words.isEmpty()) {
            return;
        }
        Map<String, Word> wanted = new LinkedHashMap<>();
        words.forEach(word -> wanted.put(word.norm(), word));
        List<Word> taken = store.findWords(wanted.keySet()).stream().filter(word -> word.gradeId() != ownGradeId)
                .toList();
        if (taken.isEmpty()) {
            return;
        }
        Word hit = taken.get(0);
        Word mine = wanted.get(hit.norm());
        String owner = store.findGrade(hit.gradeId()).map(MaterialGrade::code).orElse("别的牌号");
        if (mine.name()) {
            throw new BizException(MaterialErrorCode.GRADE_CONFLICT, MaterialErrorCode.GRADE_CONFLICT.message() + "：“"
                    + mine.text() + "”" + (hit.name() ? "已经是标准牌号" : "是牌号“" + owner + "”的别名"));
        }
        throw new BizException(MaterialErrorCode.GRADE_ALIAS_CONFLICT, MaterialErrorCode.GRADE_ALIAS_CONFLICT.message()
                + "：“" + mine.text() + "”" + (hit.name() ? "是标准牌号" : "是牌号“" + owner + "”的别名"));
    }

    private static String text(String label, String value) {
        return MaterialRules.optionalText(label, value, MaterialRules.MAX_WORD_LENGTH);
    }

    private static void diff(List<String> parts, String label, String before, String after) {
        if (!Objects.equals(before, after)) {
            parts.add(label + "从“" + (before == null ? "空" : before) + "”改成“" + (after == null ? "空" : after) + "”");
        }
    }

    private static AuditValues values(MaterialGrade g, List<String> aliases) {
        return AuditValues.builder().platformParam("标准牌号", g.code()).platformParam("钢种", g.steelFamily())
                .platformParam("执行标准", g.standard()).platformParam("国标", g.gbGrade())
                .platformParam("美标", g.astmGrade()).platformParam("日标", g.jisGrade())
                .platformParam("欧标", g.enGrade()).platformParam("状态", g.status().name())
                .platformParam("别名", aliases.isEmpty() ? null : String.join("、", aliases)).build();
    }
}
