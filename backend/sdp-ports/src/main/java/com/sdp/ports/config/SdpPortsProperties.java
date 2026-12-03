package com.sdp.ports.config;

import com.sdp.ports.certification.CertificationStatus;
import com.sdp.ports.notification.NotificationChannel;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 端口的配置（前缀 {@code sdp.ports}）。每个端口有一项 {@code provider} 选实现，另有若干只对本地替身起作用的选项。
 *
 * <p>{@code provider} 没有默认值：不配置就不登记任何实现。取值见 {@link PortProvider}。
 */
@ConfigurationProperties(prefix = "sdp.ports")
public class SdpPortsProperties {

    private final EnterpriseCertification enterpriseCertification = new EnterpriseCertification();
    private final Payment payment = new Payment();
    private final BankTransfer bankTransfer = new BankTransfer();
    private final Invoice invoice = new Invoice();
    private final Signature signature = new Signature();
    private final Notification notification = new Notification();
    private final ObjectStorage objectStorage = new ObjectStorage();
    private final InviteRegistration inviteRegistration = new InviteRegistration();
    private final Identity identity = new Identity();

    public EnterpriseCertification getEnterpriseCertification() {
        return enterpriseCertification;
    }

    public Payment getPayment() {
        return payment;
    }

    public BankTransfer getBankTransfer() {
        return bankTransfer;
    }

    public Invoice getInvoice() {
        return invoice;
    }

    public Signature getSignature() {
        return signature;
    }

    public Notification getNotification() {
        return notification;
    }

    public ObjectStorage getObjectStorage() {
        return objectStorage;
    }

    public InviteRegistration getInviteRegistration() {
        return inviteRegistration;
    }

    public Identity getIdentity() {
        return identity;
    }

    /** 各端口共有的一项：选实现。 */
    public abstract static class PortSettings {

        /** 用哪种实现：stub、huodaizi，个别端口还可以是 none。没有默认值。 */
        private String provider;

        public String getProvider() {
            return provider;
        }

        public void setProvider(String provider) {
            this.provider = provider;
        }
    }

    public static class EnterpriseCertification extends PortSettings {

        private final Stub stub = new Stub();

        public Stub getStub() {
            return stub;
        }

        public static class Stub {

            /** 替身启动时就有的企业。不在这里、也没有用替身方法登记的企业，一律查不到。 */
            private List<Enterprise> enterprises = new ArrayList<>();

            public List<Enterprise> getEnterprises() {
                return enterprises;
            }

            public void setEnterprises(List<Enterprise> enterprises) {
                this.enterprises = enterprises;
            }
        }

        public static class Enterprise {

            private long enterpriseId;
            private String name;
            private String creditCode;
            private CertificationStatus status = CertificationStatus.CERTIFIED;

            /** 营业执照经营范围。不配就用替身的示例文字。 */
            private String businessScope;

            public long getEnterpriseId() {
                return enterpriseId;
            }

            public void setEnterpriseId(long enterpriseId) {
                this.enterpriseId = enterpriseId;
            }

            public String getName() {
                return name;
            }

            public void setName(String name) {
                this.name = name;
            }

            public String getCreditCode() {
                return creditCode;
            }

            public void setCreditCode(String creditCode) {
                this.creditCode = creditCode;
            }

            public CertificationStatus getStatus() {
                return status;
            }

            public void setStatus(CertificationStatus status) {
                this.status = status;
            }

            public String getBusinessScope() {
                return businessScope;
            }

            public void setBusinessScope(String businessScope) {
                this.businessScope = businessScope;
            }
        }
    }

    public static class Payment extends PortSettings {

        private final Stub stub = new Stub();

        public Stub getStub() {
            return stub;
        }

        public static class Stub {

            /** 查询待支付的支付单时，是否自动按金额尾数规则给出结果。默认关闭。 */
            private boolean autoSettle = false;

            /** 收银台地址的前缀。替身没有收银台页面，默认是不可解析的地址。 */
            private String cashierBaseUrl = "https://stub.invalid/cashier";

            public boolean isAutoSettle() {
                return autoSettle;
            }

            public void setAutoSettle(boolean autoSettle) {
                this.autoSettle = autoSettle;
            }

            public String getCashierBaseUrl() {
                return cashierBaseUrl;
            }

            public void setCashierBaseUrl(String cashierBaseUrl) {
                this.cashierBaseUrl = cashierBaseUrl;
            }
        }
    }

    public static class BankTransfer extends PortSettings {

        private final Stub stub = new Stub();

        public Stub getStub() {
            return stub;
        }

        public static class Stub {

            /** 提交核销申请时，是否自动按金额尾数规则生成一笔银行到账。默认打开。 */
            private boolean autoReceipt = true;

            public boolean isAutoReceipt() {
                return autoReceipt;
            }

            public void setAutoReceipt(boolean autoReceipt) {
                this.autoReceipt = autoReceipt;
            }
        }
    }

    public static class Invoice extends PortSettings {
    }

    public static class Signature extends PortSettings {

        private final Stub stub = new Stub();

        public Stub getStub() {
            return stub;
        }

        public static class Stub {

            /** 查询待签署的任务时，是否自动按业务编号后缀规则给出结果。默认关闭。 */
            private boolean autoSign = false;

            /** 签署页地址的前缀。替身没有签署页，默认是不可解析的地址。 */
            private String signBaseUrl = "https://stub.invalid/sign";

            public boolean isAutoSign() {
                return autoSign;
            }

            public void setAutoSign(boolean autoSign) {
                this.autoSign = autoSign;
            }

            public String getSignBaseUrl() {
                return signBaseUrl;
            }

            public void setSignBaseUrl(String signBaseUrl) {
                this.signBaseUrl = signBaseUrl;
            }
        }
    }

    public static class Notification extends PortSettings {

        private final Stub stub = new Stub();

        public Stub getStub() {
            return stub;
        }

        public static class Stub {

            /** 替身当作“已开通”的通道。站内信是本板块自己的，默认不在里面。 */
            private Set<NotificationChannel> supportedChannels =
                    EnumSet.of(NotificationChannel.SMS, NotificationChannel.EMAIL, NotificationChannel.WECHAT);

            /** 短信能不能发给未注册的手机号。设成 false 用来走“只给邀请链接、邀请码和二维码”的兜底。 */
            private boolean smsToUnregistered = true;

            /** 邮件能不能发给未注册的邮箱。 */
            private boolean emailToUnregistered = true;

            /** 同一个未注册联系人、同一个通道，在时间窗口内最多发几条。 */
            private int rateLimitMax = 5;

            /** 频率限制的时间窗口。 */
            private Duration rateLimitWindow = Duration.ofHours(1);

            public Set<NotificationChannel> getSupportedChannels() {
                return supportedChannels;
            }

            public void setSupportedChannels(Set<NotificationChannel> supportedChannels) {
                this.supportedChannels = supportedChannels;
            }

            public boolean isSmsToUnregistered() {
                return smsToUnregistered;
            }

            public void setSmsToUnregistered(boolean smsToUnregistered) {
                this.smsToUnregistered = smsToUnregistered;
            }

            public boolean isEmailToUnregistered() {
                return emailToUnregistered;
            }

            public void setEmailToUnregistered(boolean emailToUnregistered) {
                this.emailToUnregistered = emailToUnregistered;
            }

            public int getRateLimitMax() {
                return rateLimitMax;
            }

            public void setRateLimitMax(int rateLimitMax) {
                this.rateLimitMax = rateLimitMax;
            }

            public Duration getRateLimitWindow() {
                return rateLimitWindow;
            }

            public void setRateLimitWindow(Duration rateLimitWindow) {
                this.rateLimitWindow = rateLimitWindow;
            }
        }
    }

    public static class ObjectStorage extends PortSettings {

        private final Stub stub = new Stub();

        public Stub getStub() {
            return stub;
        }

        public static class Stub {

            /** 替身放文件的本地目录。不配置时用系统临时目录下的 sdp-stub-object-storage。 */
            private String directory;

            public String getDirectory() {
                return directory;
            }

            public void setDirectory(String directory) {
                this.directory = directory;
            }
        }
    }

    public static class InviteRegistration extends PortSettings {

        private final Stub stub = new Stub();

        public Stub getStub() {
            return stub;
        }

        public static class Stub {

            /** 注册入口地址的前缀。替身没有注册页面，默认是不可解析的地址。 */
            private String registrationBaseUrl = "https://stub.invalid/register";

            public String getRegistrationBaseUrl() {
                return registrationBaseUrl;
            }

            public void setRegistrationBaseUrl(String registrationBaseUrl) {
                this.registrationBaseUrl = registrationBaseUrl;
            }
        }
    }

    public static class Identity extends PortSettings {

        private final Stub stub = new Stub();

        public Stub getStub() {
            return stub;
        }

        public static class Stub {

            /**
             * 替身登录 Cookie 的签名密钥，Base64 编码，解码后至少 32 字节。<b>没有默认值</b>，用替身就必须配置；
             * 三个有页面接口的应用要配同一个值。生成办法：openssl rand -base64 32。
             */
            private String signingKey;

            /** 替身登录的有效期。 */
            private Duration sessionTtl = Duration.ofHours(12);

            /** 替身登录 Cookie 要不要带 Secure 属性。用 HTTPS 访问的环境配成 true。 */
            private boolean cookieSecure;

            public String getSigningKey() {
                return signingKey;
            }

            public void setSigningKey(String signingKey) {
                this.signingKey = signingKey;
            }

            public Duration getSessionTtl() {
                return sessionTtl;
            }

            public void setSessionTtl(Duration sessionTtl) {
                this.sessionTtl = sessionTtl;
            }

            public boolean isCookieSecure() {
                return cookieSecure;
            }

            public void setCookieSecure(boolean cookieSecure) {
                this.cookieSecure = cookieSecure;
            }
        }
    }
}
