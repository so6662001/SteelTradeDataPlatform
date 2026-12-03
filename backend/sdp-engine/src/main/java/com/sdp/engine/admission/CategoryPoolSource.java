package com.sdp.engine.admission;

import java.util.List;
import java.util.Objects;

/**
 * 品类有效池的家数从哪来（端口）。某个资格大类的品类有效池 = 在池企业里申报经营这个大类的企业（PRD 08 第 2.3 节，PV-119）。
 *
 * <p>数据池在后面的任务里做（T-M3-11），现在没有数据来源，所以默认的实现是 {@link #UNAVAILABLE}：
 * 哪一天的家数都不知道。准入组件对“不知道”的日期一律按不足处理，不返回数据——不编数，也不当作够。
 *
 * <p><b>T-M3-11 要接的</b>：提供这个接口的一个实现（登记成 Bean 就会顶掉默认的），按下面的口径给家数：
 * <ul>
 *   <li>主体的购买主体的数据池，按业务日期当日生效的池成员算，不含冻结的成员</li>
 *   <li>只数当日有有效的“经营大类申报”包含这个大类的成员；按申报算，不按上传数据算（DN-129）</li>
 *   <li>家数在一段日期里不变的合成一段返回；各段不重叠、都在所问的范围里。没有把握的日期不要返回</li>
 * </ul>
 * 够不够 N_min 不在实现里判断：准入组件拿家数去调披露内核的 judgePool，每个资格大类、每一段各一次。
 */
public interface CategoryPoolSource {

    /** 没有来源：哪一天的家数都不知道。 */
    CategoryPoolSource UNAVAILABLE = (subject, categoryCode, span) -> List.of();

    /**
     * 一个大类在一段业务日期里各天的品类有效池家数。
     *
     * @param subject      取自登录态的主体
     * @param categoryCode 资格大类的编码
     * @param span         所问的业务日期范围
     * @return 家数不变的日期段，互不重叠，都在 span 里面；没有返回的日期按“不知道”处理
     */
    List<PoolCount> effectivePools(QuerySubject subject, String categoryCode, DateSpan span);

    /**
     * 一段日期里的家数。
     *
     * @param span        业务日期段
     * @param enterprises 这段日期里每一天的品类有效池家数
     */
    record PoolCount(DateSpan span, int enterprises) {

        public PoolCount {
            Objects.requireNonNull(span, "span");
            if (enterprises < 0) {
                throw new IllegalArgumentException("家数不能是负数");
            }
        }
    }
}
