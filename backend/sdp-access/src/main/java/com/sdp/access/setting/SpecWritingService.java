package com.sdp.access.setting;

import com.sdp.access.AccessEnv;
import com.sdp.access.AccessTime;
import com.sdp.access.setting.persistence.biz.JdbcSpecWritingStore;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.Permissions;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.error.BizException;
import com.sdp.common.id.IdGenerator;
import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 企业自己声明焊管、镀锌管的规格写法（DN-131、PV-131；PRD V1.3 的 US-D36，PG-D05 的“规格写法声明”）：
 * 看现在的声明、改声明、看变更记录。
 *
 * <p>固定的规则：
 * <ul>
 *   <li>三选一：自动识别（默认，没有声明过就是它）、公称口径、外径；只有焊管、镀锌管能声明（3950）；</li>
 *   <li>没有状态机：保存即生效，一次变更留一行记录，旧的记录不改；每次变更留痕（规则变更类的“上传设置变更”）；</li>
 *   <li>声明只对之后上传的数据生效，不改已经入库的数据的归类（PV-131）：这里只存声明和它的生效时间，
 *       归一时按 {@link SpecWritingReader} 取那一刻生效的声明（T-M2-09 来用）；</li>
 *   <li>选的品名里现在的声明已经是要改成的那一种的跳过；一个都不用改时报 3951（原型“与当前声明相同，无需保存”）；</li>
 *   <li>企业只取登录态里的；两个人同时改同一个品名，后到的报 3952。</li>
 * </ul>
 *
 * <p><b>以下四点业务方 2026-12-01 确认</b>（需求文档 V0.15 的 DN-131 和 21.15，PRD V1.4 的 US-D36、09 第 6.4 节第 14 至 17 项）：
 * <ol>
 *   <li>按企业设置，焊管、镀锌管各一条，不分来源系统；可以两个品名一起设；</li>
 *   <li>正式环境、沙箱环境各设各的，沙箱的声明只影响沙箱的数据；</li>
 *   <li>企业管理员和数据管理员都能改，接口对接员只能看。只读成员暂按看不到，OQ-261。
 *       这里不写死角色：只认权限矩阵里“规格写法声明”这一行（{@code Feature.DN_SPEC_WRITING}，PRD 01 第 3.4 节），
 *       看要查看权限，改要操作权限；不和上传粒度共用一行（上传粒度数据管理员只能看）；</li>
 *   <li>保存即生效；“之后上传”按平台收到这批数据的时间和声明的生效时间比，不按业务日期。
 *       所以改声明以后再补传或更正的历史业务日期的数据按新声明归类（残余风险归 N-90，不另加限制）。</li>
 * </ol>
 *
 * <p>不发通知：PRD 08 第 8 节没有和声明有关的通知事件。只经营非钢材的企业没有这一项，那是页面不显示这一块；
 * 这里不认企业经营什么（sdp-access 不能引用企业档案的模块），这样的企业调了也只是存了一条用不上的声明〔没有做〕。
 */
public class SpecWritingService {

    /** 审计里的对象类型。对象标识是这次保存里第一条变更的内部标识。 */
    public static final String OBJECT_DECLARATION = "SPEC_WRITING_DECLARATION";

    public static final int MAX_PAGE_SIZE = 100;

    private static final int MAX_NAME_LENGTH = 64;

    private final JdbcSpecWritingStore declarations;
    private final TransactionOperations bizTransaction;
    private final AuditLogger auditLogger;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public SpecWritingService(JdbcSpecWritingStore declarations, TransactionOperations bizTransaction,
            AuditLogger auditLogger, IdGenerator idGenerator, Clock clock) {
        this.declarations = declarations;
        this.bizTransaction = bizTransaction;
        this.auditLogger = auditLogger;
        this.idGenerator = idGenerator;
        this.clock = clock;
    }

    /**
     * 一个品名现在的声明。
     *
     * @param effectiveAt 现在的声明的生效时间；没有声明过（按自动识别）为 null
     */
    public record Current(SpecWritingProduct product, SpecWriting writing, LocalDateTime effectiveAt) {
    }

    /**
     * 一个环境里焊管、镀锌管现在的声明，焊管在前。
     *
     * @param canChange 当前登录的人能不能改声明（有“规格写法声明”的操作权限）；页面按它决定给不给修改的入口
     */
    public record Overview(AccessEnv env, List<Current> items, boolean canChange) {
    }

    /** 登录企业在一个环境里现在的声明。 */
    public Overview overview(AccessEnv env) {
        long enterpriseId = enterpriseOf(Permissions.require(Feature.DN_SPEC_WRITING, AccessLevel.READ));
        if (env == null) {
            throw new BizException(UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
        }
        return overviewOf(enterpriseId, env);
    }

    /**
     * 改声明，保存即生效。
     *
     * @param productIds 要改的品名（主数据的品名标识），一个或者两个；重复的只算一次
     * @param writing    改成哪一种
     * @return 改完以后这个环境里现在的声明
     */
    public Overview change(AccessEnv env, Collection<Long> productIds, SpecWriting writing) {
        CurrentUser user = Permissions.require(Feature.DN_SPEC_WRITING, AccessLevel.OPERATE);
        long enterpriseId = enterpriseOf(user);
        if (env == null || writing == null || productIds == null || productIds.isEmpty()
                || productIds.stream().anyMatch(each -> each == null)) {
            throw new BizException(UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
        }
        Map<SpecWritingProduct, Optional<SpecWritingDeclaration>> selected = new EnumMap<>(SpecWritingProduct.class);
        for (Long productId : productIds) {
            SpecWritingProduct product = SpecWritingProduct.of(productId).orElseThrow(
                    () -> new BizException(UploadSettingErrorCode.SPEC_WRITING_PRODUCT_NOT_SUPPORTED));
            selected.computeIfAbsent(product, each -> declarations.latest(enterpriseId, env, each.productId()));
        }
        LocalDateTime now = AccessTime.now(clock).truncatedTo(ChronoUnit.MILLIS);
        List<SpecWritingDeclaration> changes = new ArrayList<>();
        AuditValues.Builder before = AuditValues.builder().put("环境", env);
        AuditValues.Builder after = AuditValues.builder().put("环境", env);
        selected.forEach((product, latest) -> {
            SpecWriting current = latest.map(SpecWritingDeclaration::toWriting).orElse(SpecWriting.DEFAULT);
            if (current == writing) {
                return;
            }
            // 生效时间一定晚于上一次的：几台机器的钟差一点，也不让新的声明排到旧的前面
            LocalDateTime effectiveAt = latest.map(SpecWritingDeclaration::effectiveAt)
                    .filter(previous -> !now.isAfter(previous)).map(previous -> previous.plus(1, ChronoUnit.MILLIS))
                    .orElse(now);
            changes.add(new SpecWritingDeclaration(0L, enterpriseId, env, product.productId(),
                    latest.map(SpecWritingDeclaration::changeSeq).orElse(0) + 1, current, writing, effectiveAt,
                    user.userId(), nameOf(user), now));
            before.put(product.productName(), current.label());
            after.put(product.productName(), writing.label());
            after.put(product.productName() + "的生效时间", effectiveAt);
        });
        if (changes.isEmpty()) {
            throw new BizException(UploadSettingErrorCode.SPEC_WRITING_SAME_AS_CURRENT);
        }
        // 标识倒着发：变更记录按标识从大到小排，同一次保存里焊管排在镀锌管前面（和原型的记录表一样）
        List<SpecWritingDeclaration> rows = new ArrayList<>();
        for (int i = changes.size() - 1; i >= 0; i--) {
            SpecWritingDeclaration each = changes.get(i);
            rows.add(0, new SpecWritingDeclaration(idGenerator.nextId(), each.enterpriseId(), each.env(),
                    each.productId(), each.changeSeq(), each.fromWriting(), each.toWriting(), each.effectiveAt(),
                    each.changedBy(), each.changedByName(), each.createdAt()));
        }

        AuditEvent event = AuditEvent.of(AuditAction.UPLOAD_SETTING_CHANGE)
                .object(OBJECT_DECLARATION, rows.get(0).declarationId()).summary("修改规格写法声明").build();
        return auditLogger.call(event, op -> {
            try {
                // 两个品名一起设时要么都存上要么都不存
                bizTransaction.executeWithoutResult(tx -> rows.forEach(declarations::insert));
            } catch (DuplicateKeyException e) {
                // 别人刚改过其中一个品名的声明
                throw new BizException(UploadSettingErrorCode.SPEC_WRITING_CONFLICT);
            }
            op.before(before.build());
            op.after(after.build());
            return overviewOf(enterpriseId, env);
        });
    }

    /**
     * 登录企业的声明变更记录，新的在前，键集翻页。
     *
     * @param env    只看这个环境的；不限为 null（原型的记录表两个环境放在一起，有“环境”一列）
     * @param cursor 上一页给的游标；第一页为 null
     */
    public KeysetPage<SpecWritingDeclaration> page(AccessEnv env, String cursor, int pageSize) {
        long enterpriseId = enterpriseOf(Permissions.require(Feature.DN_SPEC_WRITING, AccessLevel.READ));
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new BizException(UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
        }
        Long after = cursor == null || cursor.isBlank() ? null
                : (Long) KeysetCursor.decode(cursor, Long.class).get(0);
        List<SpecWritingDeclaration> rows = declarations.page(enterpriseId, env, after,
                JdbcSpecWritingStore.ORDER.fetchSize(pageSize));
        return JdbcSpecWritingStore.ORDER.page(rows, pageSize, row -> List.of(row.declarationId()));
    }

    private Overview overviewOf(long enterpriseId, AccessEnv env) {
        List<Current> items = new ArrayList<>();
        for (SpecWritingProduct product : SpecWritingProduct.values()) {
            Optional<SpecWritingDeclaration> latest = declarations.latest(enterpriseId, env, product.productId());
            items.add(new Current(product, latest.map(SpecWritingDeclaration::toWriting).orElse(SpecWriting.DEFAULT),
                    latest.map(SpecWritingDeclaration::effectiveAt).orElse(null)));
        }
        return new Overview(env, items, Permissions.has(Feature.DN_SPEC_WRITING, AccessLevel.OPERATE));
    }

    private static long enterpriseOf(CurrentUser user) {
        if (user.enterpriseId() == null) {
            throw new BizException(UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
        }
        return user.enterpriseId();
    }

    /** 记在变更上的姓名：账号上没有登记姓名时为 null；太长的截到列宽。 */
    private static String nameOf(CurrentUser user) {
        String name = user.userName() == null ? "" : user.userName().strip();
        if (name.isEmpty()) {
            return null;
        }
        return name.length() <= MAX_NAME_LENGTH ? name : name.substring(0, MAX_NAME_LENGTH);
    }
}
