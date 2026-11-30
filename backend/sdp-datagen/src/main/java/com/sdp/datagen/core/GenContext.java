package com.sdp.datagen.core;

import com.sdp.datagen.scale.ScaleProfile;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * 一次造数的全部输入：档位、种子、基准日期，加上库里已有的基础数据。
 * 同样的输入造出来的数据一模一样。
 */
public final class GenContext {

    /** 没指定种子时用的种子。 */
    public static final long DEFAULT_SEED = 20_260_101L;

    private final ScaleProfile profile;
    private final long seed;
    private final LocalDate asOf;
    private final ReferenceData reference;
    private final GenRandom random;
    private volatile List<ReferenceData.City> cities;

    /**
     * @param asOf      基准日期：造出来的数据就像是“这一天”看到的样子，历史窗口是它之前的若干天，
     *                  所有时间都在它之前。数据里不会出现运行那一刻的时间
     * @param reference 库里已有的基础数据；用到的时候才去读
     */
    public GenContext(ScaleProfile profile, long seed, LocalDate asOf, ReferenceData reference) {
        this.profile = Objects.requireNonNull(profile);
        this.seed = seed;
        this.asOf = Objects.requireNonNull(asOf);
        this.reference = Objects.requireNonNull(reference);
        this.random = new GenRandom(seed);
    }

    public ScaleProfile profile() {
        return profile;
    }

    public long seed() {
        return seed;
    }

    public LocalDate asOf() {
        return asOf;
    }

    public GenRandom random() {
        return random;
    }

    /** 基准日期的零点。造出来的时间都早于它。 */
    public LocalDateTime asOfStart() {
        return asOf.atStartOfDay();
    }

    /** 历史窗口的第一天。 */
    public LocalDate windowStart() {
        return asOf.minusDays(profile.historyDays());
    }

    /** 启用的地级行政区。只读一次。 */
    public List<ReferenceData.City> cities() {
        List<ReferenceData.City> loaded = cities;
        if (loaded == null) {
            synchronized (this) {
                loaded = cities;
                if (loaded == null) {
                    loaded = List.copyOf(reference.enabledCities());
                    cities = loaded;
                }
            }
        }
        return loaded;
    }
}
