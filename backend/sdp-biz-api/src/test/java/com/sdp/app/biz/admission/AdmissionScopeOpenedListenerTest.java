package com.sdp.app.biz.admission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActorType;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.error.BizException;
import com.sdp.enterprise.admission.AcceptedCategoryLookup;
import com.sdp.enterprise.admission.AdmissionErrorCode;
import com.sdp.enterprise.admission.AdmissionReviewService;
import com.sdp.enterprise.admission.CategoryAcceptance;
import com.sdp.masterdata.category.CategoryEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

/** 品类树的受理范围扩大以后通知登记意向的企业：监听器什么时候调、带什么调、出错怎么办。不连库。 */
class AdmissionScopeOpenedListenerTest {

    private final AdmissionReviewService review = mock(AdmissionReviewService.class);
    private final AcceptedCategoryLookup categories = mock(AcceptedCategoryLookup.class);
    private final AdmissionScopeOpenedListener listener = new AdmissionScopeOpenedListener(provider(review),
            provider(categories));

    @Test
    void 新纳入受理范围的大类_用系统任务的身份去通知() {
        List<String> codes = List.of("CEMENT");
        when(categories.lookup(codes)).thenReturn(Map.of("CEMENT", accepted("CEMENT")));
        List<AuditActor> actors = new ArrayList<>();
        when(review.onCategoriesAccepted(codes)).thenAnswer(call -> {
            actors.add(AuditActors.current().orElse(null));
            return 3;
        });

        listener.on(new CategoryEvent.AcceptanceChanged(codes, List.of()));

        verify(review).onCategoriesAccepted(codes);
        assertThat(actors).hasSize(1);
        assertThat(actors.get(0).type()).isEqualTo(AuditActorType.SYSTEM);
        assertThat(actors.get(0).name()).isEqualTo(AdmissionScopeOpenedListener.TASK_NAME);
        assertThat(AuditActors.current()).as("通知完以后不留着系统任务的身份").isEmpty();
    }

    @Test
    void 只有移出受理范围的_不通知() {
        listener.on(new CategoryEvent.AcceptanceChanged(List.of(), List.of("CEMENT")));

        verify(categories, never()).lookup(any());
        verify(review, never()).onCategoriesAccepted(any());
    }

    @Test
    void 还没启用的_现在又不受理的_品类树里没有的_不拿去通知() {
        List<String> codes = List.of("CEMENT", "NOT_ENABLED", "CLOSED_AGAIN", "NO_SUCH");
        Map<String, CategoryAcceptance> found = new LinkedHashMap<>();
        found.put("CEMENT", accepted("CEMENT"));
        found.put("NOT_ENABLED", new CategoryAcceptance("NOT_ENABLED", "没启用", true, false, false, false));
        found.put("CLOSED_AGAIN", new CategoryAcceptance("CLOSED_AGAIN", "又不受理了", true, true, false, false));
        found.put("NO_SUCH", CategoryAcceptance.unknown("NO_SUCH"));
        when(categories.lookup(codes)).thenReturn(found);

        listener.on(new CategoryEvent.AcceptanceChanged(codes, List.of()));

        verify(review).onCategoriesAccepted(List.of("CEMENT"));
    }

    @Test
    void 一个能通知的都没有_不调通知() {
        List<String> codes = List.of("NOT_ENABLED");
        when(categories.lookup(codes)).thenReturn(Map.of("NOT_ENABLED",
                new CategoryAcceptance("NOT_ENABLED", "没启用", true, false, false, false)));

        listener.on(new CategoryEvent.AcceptanceChanged(codes, List.of()));

        verify(review, never()).onCategoriesAccepted(any());
    }

    @Test
    void 通知出错_不往外抛_不影响品类变更() {
        List<String> codes = List.of("CEMENT");
        when(categories.lookup(codes)).thenReturn(Map.of("CEMENT", accepted("CEMENT")));
        when(review.onCategoriesAccepted(codes))
                .thenThrow(new BizException(AdmissionErrorCode.ADMISSION_SCOPE_NOT_OPENED));

        assertThatCode(() -> listener.on(new CategoryEvent.AcceptanceChanged(codes, List.of())))
                .doesNotThrowAnyException();
        assertThat(AuditActors.current()).isEmpty();
    }

    @Test
    void 应用里没有准入的审核服务_什么都不做() {
        AdmissionScopeOpenedListener bare = new AdmissionScopeOpenedListener(provider(null), provider(categories));

        assertThatCode(() -> bare.on(new CategoryEvent.AcceptanceChanged(List.of("CEMENT"), List.of())))
                .doesNotThrowAnyException();
        verify(categories, never()).lookup(any());
    }

    private static CategoryAcceptance accepted(String code) {
        return new CategoryAcceptance(code, code, true, true, true, false);
    }

    private static <T> ObjectProvider<T> provider(T bean) {
        return new ObjectProvider<>() {
            @Override
            public T getIfAvailable() {
                return bean;
            }
        };
    }
}
