package com.sdp.enterprise.listing;

import com.sdp.enterprise.buyer.BuyerActivationListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 一个购买主体成为有效的以后，给现在已上架的经销企业在它这里各补一个匿名编号（PV-73）；已经有的编号不动。
 *
 * <p>被调用时那次改动的事务刚提交、连接还没有放开，所以补编号用自己的事务，否则写了不会提交。
 * 这里失败了不重试：读编号的时候发现没有会当场补（{@link AnonymousCodeService#codeOf}），不会一直缺着。
 */
public class ListingBuyerActivationListener implements BuyerActivationListener {

    private static final Logger log = LoggerFactory.getLogger(ListingBuyerActivationListener.class);

    private final AnonymousCodeService anonymousCodes;
    private final TransactionTemplate ownTransaction;

    public ListingBuyerActivationListener(AnonymousCodeService anonymousCodes,
            PlatformTransactionManager bizTransactionManager) {
        this.anonymousCodes = anonymousCodes;
        TransactionTemplate own = new TransactionTemplate(bizTransactionManager);
        own.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.ownTransaction = own;
    }

    @Override
    public void onBuyerActivated(long buyerId) {
        Integer created = ownTransaction.execute(tx -> anonymousCodes.backfillForBuyer(buyerId));
        log.info("购买主体成为有效，给已上架的企业补了匿名编号。buyerId={} 新生成={}", buyerId, created);
    }
}
