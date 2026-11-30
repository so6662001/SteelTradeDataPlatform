package com.sdp.enterprise.listing;

import com.sdp.common.paging.KeysetPage;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.buyer.Buyer;
import com.sdp.enterprise.buyer.BuyerQueries;
import com.sdp.enterprise.buyer.BuyerStatus;
import com.sdp.enterprise.listing.persistence.biz.JdbcAnonymousCodeStore;
import com.sdp.enterprise.listing.persistence.biz.JdbcAnonymousCodeStore.NewCode;
import com.sdp.enterprise.listing.persistence.biz.JdbcAnonymousCodeStore.StoredCode;
import com.sdp.enterprise.listing.persistence.biz.JdbcListingStore;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.random.RandomGenerator;

/**
 * 匿名编号的生成和读取（PV-73）：一家下游企业在每个购买主体（上游主体）那里各有一个编号，互不相同，定了以后不变。
 *
 * <p>什么时候生成：
 * <ul>
 *   <li>上架审核通过时，给当时全部有效的购买主体各生成一个（{@link #generateFor}），不论企业选的是哪种上架方式——
 *       以后切换成匿名时用的就是这一个；</li>
 *   <li>审核通过以后才出现的购买主体：它成为有效的购买主体时调 {@link #backfillForBuyer}，给已上架的企业补上；</li>
 *   <li>读的时候发现还没有（上面两步漏了）：{@link #codeOf} 当场补一个。</li>
 * </ul>
 *
 * <p>这些都是内部入口，不检查权限，由调用的流程负责；实名和编号的对应关系只在平台内部，不要把它交给任何厂家。
 * 只有业务后台的数据库账号能读写匿名编号表。
 */
public class AnonymousCodeService {

    /** 一批处理多少个购买主体、多少家企业。 */
    static final int BATCH = 100;

    /** 序号撞了以后最多再换几轮。24 万个序号里已经用掉两万个时，一轮撞上的概率不到一成，十轮都撞上可以当作不会发生。 */
    static final int MAX_ROUNDS = 10;

    private final JdbcAnonymousCodeStore codes;
    private final JdbcListingStore listings;
    private final BuyerQueries buyers;
    private final RandomGenerator random;
    private final Clock clock;

    public AnonymousCodeService(JdbcAnonymousCodeStore codes, JdbcListingStore listings, BuyerQueries buyers,
            RandomGenerator random, Clock clock) {
        this.codes = codes;
        this.listings = listings;
        this.buyers = buyers;
        this.random = random;
        this.clock = clock;
    }

    /**
     * 给这家企业在现在全部有效的购买主体那里各生成一个编号；已经有的不动。可以重复调用。
     *
     * @return 新生成了几个
     */
    public int generateFor(long enterpriseId) {
        int created = 0;
        String cursor = null;
        do {
            KeysetPage<Buyer> page = buyers.pageActiveBuyers(cursor, BATCH);
            List<Long> buyerIds = page.items().stream().map(Buyer::buyerId).toList();
            Map<Long, String> existing = codes.findForBuyers(enterpriseId, buyerIds);
            List<long[]> missing = new ArrayList<>();
            for (Long buyerId : buyerIds) {
                if (!existing.containsKey(buyerId)) {
                    missing.add(new long[] {enterpriseId, buyerId});
                }
            }
            created += insertMissing(missing);
            cursor = page.nextCursor();
        } while (cursor != null);
        return created;
    }

    /**
     * 一个购买主体刚成为有效的：给现在已上架的企业在它这里各补一个编号；已经有的不动。可以重复调用。
     *
     * @return 新生成了几个
     */
    public int backfillForBuyer(long buyerId) {
        int created = 0;
        LocalDateTime afterChangedAt = null;
        long afterId = 0;
        while (true) {
            List<Listing> batch = listings.scanByStatus(ListingStatus.LISTED, afterChangedAt, afterId, BATCH);
            List<Long> enterpriseIds = batch.stream().map(Listing::enterpriseId).toList();
            Map<Long, String> existing = codes.findForEnterprises(enterpriseIds, buyerId);
            List<long[]> missing = new ArrayList<>();
            for (Long enterpriseId : enterpriseIds) {
                if (!existing.containsKey(enterpriseId)) {
                    missing.add(new long[] {enterpriseId, buyerId});
                }
            }
            created += insertMissing(missing);
            if (batch.size() < BATCH) {
                return created;
            }
            Listing last = batch.get(batch.size() - 1);
            afterChangedAt = last.statusChangedAt();
            afterId = last.enterpriseId();
        }
    }

    /**
     * 这家企业在这个购买主体那里的编号的序号部分。还没有的当场生成：前提是企业上架过（通过过审核）、购买主体是有效的，
     * 否则为空。
     */
    public Optional<String> codeOf(long enterpriseId, long buyerId) {
        Optional<String> found = codes.find(enterpriseId, buyerId);
        if (found.isPresent()) {
            return found;
        }
        boolean everListed = listings.find(enterpriseId).map(listing -> listing.listedAt() != null).orElse(false);
        boolean activeBuyer = buyers.find(buyerId).map(buyer -> buyer.status() == BuyerStatus.ACTIVE).orElse(false);
        if (!everListed || !activeBuyer) {
            return Optional.empty();
        }
        List<long[]> missing = new ArrayList<>();
        missing.add(new long[] {enterpriseId, buyerId});
        insertMissing(missing);
        return codes.find(enterpriseId, buyerId);
    }

    /** 这家企业的编号，按购买主体的标识升序，最多 limit 个。第一批 afterBuyerId 传 0。 */
    public List<StoredCode> page(long enterpriseId, long afterBuyerId, int limit) {
        return codes.page(enterpriseId, afterBuyerId, limit);
    }

    /**
     * 给这些（企业，购买主体）各写一个随机的序号。序号在那个购买主体下面已经被用了的那一行插不进去，换一个序号再来；
     * 别的请求刚好先给同一对写了编号的，那一对就不用再写。
     */
    private int insertMissing(List<long[]> pairs) {
        int created = 0;
        List<long[]> remaining = pairs;
        for (int round = 0; round < MAX_ROUNDS && !remaining.isEmpty(); round++) {
            List<NewCode> rows = new ArrayList<>();
            for (long[] pair : remaining) {
                rows.add(new NewCode(pair[0], pair[1], AnonymousCodes.randomSuffix(random)));
            }
            created += codes.insertIgnore(rows, EnterpriseTime.now(clock));
            remaining = stillMissing(remaining);
        }
        if (!remaining.isEmpty()) {
            throw new IllegalStateException("匿名编号的序号连续 " + MAX_ROUNDS + " 轮都撞上了已有的，还有 "
                    + remaining.size() + " 个没有生成");
        }
        return created;
    }

    /** 这一批要么是同一家企业对多个购买主体，要么是同一个购买主体对多家企业：按相同的那一头查一次。 */
    private List<long[]> stillMissing(List<long[]> pairs) {
        long enterpriseId = pairs.get(0)[0];
        long buyerId = pairs.get(0)[1];
        boolean sameEnterprise = pairs.stream().allMatch(pair -> pair[0] == enterpriseId);
        Map<Long, String> existing = sameEnterprise
                ? codes.findForBuyers(enterpriseId, pairs.stream().map(pair -> pair[1]).toList())
                : codes.findForEnterprises(pairs.stream().map(pair -> pair[0]).toList(), buyerId);
        List<long[]> missing = new ArrayList<>();
        for (long[] pair : pairs) {
            if (!existing.containsKey(sameEnterprise ? pair[1] : pair[0])) {
                missing.add(pair);
            }
        }
        return missing;
    }
}
