package com.sdp.testsupport.env;

import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 集成测试连的环境：deploy/env.sh up 起好的那一套真的 TiDB 和 StarRocks。
 *
 * <p>连接信息的取值顺序：环境变量，deploy/.env，deploy/env.defaults。所以默认值和 deploy/env.defaults 永远一致。
 *
 * <p>环境没起来时测试失败并提示“先运行 deploy/env.sh up”，不跳过。
 * 测试自己建的表、写的数据一律用 it_ 开头，用完删掉，不动正式的表。
 *
 * <p>这个类只给地址、账号、密码，不自己连数据库：架构规则规定访问数据库的代码只能在 persistence.库名 的包里，
 * 这个模块的正式代码也在规则的检查范围内。测试要连库时在测试代码里自己建连接，例如
 * <pre>
 * SdpTestEnv env = SdpTestEnv.get();
 * JdbcTemplate admin = new JdbcTemplate(new DriverManagerDataSource(
 *         env.tidbUrl(SdpDatabase.DETAIL), env.tidbAdminAccount(), env.tidbPassword(env.tidbAdminAccount())));
 * </pre>
 *
 * <p>为什么不用 Testcontainers 另起一套：开发机只有 16 GB 内存，这套环境已经占了约 5 GB，
 * TiKV 空载就要 2 GB，再起第二套 TiDB 和 StarRocks 放不下。Testcontainers 的编排留给 T-M0-09。
 */
public final class SdpTestEnv {

    /** 测试自己建的表、写的数据的前缀。 */
    public static final String IT_PREFIX = "it_";

    private static final String HINT = "先运行 deploy/env.sh up 把测试环境起起来，再跑测试"
            + "（集成测试连的是这套环境里真的 TiDB 和 StarRocks，不会自己另起）";

    /** 身份端口本地替身的登录 Cookie 签名密钥：每次运行测试随机生成一个，不写在任何文件里。 */
    private static final String STUB_LOGIN_SIGNING_KEY = randomKey();

    private static final SdpTestEnv INSTANCE = new SdpTestEnv();

    private final Path repoRoot;
    private final Map<String, String> values = new LinkedHashMap<>();
    private volatile boolean verified;

    private SdpTestEnv() {
        this.repoRoot = findRepoRoot();
        load(repoRoot.resolve("deploy/env.defaults"));
        load(repoRoot.resolve("deploy/.env"));
    }

    public static SdpTestEnv get() {
        return INSTANCE;
    }

    /** 仓库根目录（有 deploy/env.defaults 的那一层）。 */
    public Path repoRoot() {
        return repoRoot;
    }

    /** 取一项配置：环境变量优先，其次 deploy/.env，再次 deploy/env.defaults。 */
    public String value(String name) {
        String fromEnv = System.getenv(name);
        if (fromEnv != null && !fromEnv.isBlank()) {
            return fromEnv;
        }
        String value = values.get(name);
        if (value == null) {
            throw new IllegalStateException("deploy/env.defaults 里没有 " + name);
        }
        return value;
    }

    // ------------------------------------------------------------ 地址

    public String host() {
        String bind = value("BIND_ADDR");
        return "0.0.0.0".equals(bind) ? "127.0.0.1" : bind;
    }

    public String tidbAddress() {
        return host() + ":" + value("TIDB_PORT");
    }

    public String tidbUrl(SdpDatabase database) {
        return "jdbc:mysql://" + tidbAddress() + "/" + database.schema();
    }

    public String starrocksAddress() {
        return host() + ":" + value("STARROCKS_QUERY_PORT");
    }

    public String starrocksUrl() {
        return "jdbc:mysql://" + starrocksAddress() + "/" + SdpDatabase.FACT.schema();
    }

    /** Stream Load 走的地址。不是 8030：8030 会把请求转到容器内部才认得的地址上。 */
    public String starrocksLoadUrl() {
        return "http://" + host() + ":" + value("STARROCKS_LOAD_PORT");
    }

    // ------------------------------------------------------------ 账号

    public String tidbPassword(String account) {
        if ("root".equals(account)) {
            return value("TIDB_ROOT_PASSWORD");
        }
        if (!account.startsWith("sdp_")) {
            throw new IllegalArgumentException("不认识的交易库账号 " + account);
        }
        return value("TIDB_PW_" + account.substring(4).toUpperCase(Locale.ROOT));
    }

    public String starrocksPassword(String account) {
        if ("root".equals(account)) {
            return value("STARROCKS_ROOT_PASSWORD");
        }
        if (!account.startsWith("sdp_")) {
            throw new IllegalArgumentException("不认识的分析库账号 " + account);
        }
        return value("STARROCKS_PW_" + account.substring(4).toUpperCase(Locale.ROOT));
    }

    /** 字段加密的本地主密钥（Base64），只用于测试环境。 */
    public String localMasterKey() {
        return value("SDP_CRYPTO_LOCAL_MASTER_KEY");
    }

    /**
     * 某个应用连测试环境要设置的环境变量，名字和各应用 application.yml 里引用的一样。
     * 每个应用拿到的是它自己账号的密码。有页面接口的三个应用另外带上身份端口的配置（本地替身）。
     */
    public Map<String, String> appEnvironment(SdpApp app) {
        requireUp();
        Map<String, String> environment = new LinkedHashMap<>();
        environment.put("SDP_TIDB_ADDRESS", tidbAddress());
        environment.put("SDP_TIDB_PASSWORD", tidbPassword(app.transactionalAccount()));
        if (app.factAccount() != null) {
            environment.put("SDP_STARROCKS_ADDRESS", starrocksAddress());
            environment.put("SDP_STARROCKS_PASSWORD", starrocksPassword(app.factAccount()));
            environment.put("SDP_STARROCKS_LOAD_URL", starrocksLoadUrl());
        }
        environment.put("SDP_CRYPTO_LOCAL_MASTER_KEY", localMasterKey());
        if (app.servesPages()) {
            // 有页面接口的应用必须配置登录态从哪里来，没有默认值；测试里明确用本地替身
            environment.put("sdp.ports.identity.provider", "stub");
            environment.put("sdp.ports.identity.stub.signing-key", STUB_LOGIN_SIGNING_KEY);
        }
        return environment;
    }

    /**
     * 某个应用的数据源配置项（sdp.datasource.*）：它能用的每个库各一组，用它自己的账号。
     * 不起整个应用、只起数据源的测试用这个。
     */
    public Map<String, String> dataSourceProperties(SdpApp app) {
        requireUp();
        Map<String, String> properties = new LinkedHashMap<>();
        properties.put("spring.application.name", app.artifactId());
        for (SdpDatabase database : app.allowedDatabases()) {
            String prefix = "sdp.datasource." + database.segment() + ".";
            if (database.inTransactionalDatabase()) {
                properties.put(prefix + "url", tidbUrl(database));
                properties.put(prefix + "username", app.transactionalAccount());
                properties.put(prefix + "password", tidbPassword(app.transactionalAccount()));
            } else {
                properties.put(prefix + "url", starrocksUrl());
                properties.put(prefix + "username", app.factAccount());
                properties.put(prefix + "password", starrocksPassword(app.factAccount()));
                if ("sdp_fact_writer".equals(app.factAccount())) {
                    properties.put(prefix + "stream-load-url", starrocksLoadUrl());
                }
            }
        }
        return properties;
    }

    // ------------------------------------------------------------ 测试用的临时表

    /** 交易库里给测试建表、删表用的账号：迁移账号。应用账号没有建表的权限。只用来准备和清理测试数据，被测的代码不许用它。 */
    public String tidbAdminAccount() {
        return "sdp_migrator";
    }

    /** 分析库里给测试建表、删表用的账号：管理员。只用来准备和清理测试数据。 */
    public String starrocksAdminAccount() {
        return "root";
    }

    /** 检查表名是测试自己的临时表（it_ 开头）。建表、删表之前调用，防止误动正式的表。 */
    public static String requireItName(String table) {
        if (table == null || !table.matches("it_[a-z0-9_]+")) {
            throw new IllegalArgumentException("测试只能动 it_ 开头的表，不能动 " + table);
        }
        return table;
    }

    // ------------------------------------------------------------ 环境是否起来了

    /**
     * 确认测试环境已经起来。没有就抛异常，测试失败，不跳过。
     */
    public void requireUp() {
        if (verified) {
            return;
        }
        synchronized (this) {
            if (verified) {
                return;
            }
            probe("交易库 TiDB", host(), Integer.parseInt(value("TIDB_PORT")));
            probe("分析库 StarRocks 的查询端口", host(), Integer.parseInt(value("STARROCKS_QUERY_PORT")));
            probe("分析库 StarRocks 的导入端口", host(), Integer.parseInt(value("STARROCKS_LOAD_PORT")));
            verified = true;
        }
    }

    private static void probe(String what, String host, int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 3000);
        } catch (IOException e) {
            throw new IllegalStateException("连不上" + what + "（" + host + ":" + port + "）。" + HINT, e);
        }
    }

    // ------------------------------------------------------------ 读配置

    private void load(Path file) {
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String trimmed = line.trim();
                int eq = trimmed.indexOf('=');
                if (trimmed.isEmpty() || trimmed.startsWith("#") || eq <= 0) {
                    continue;
                }
                String name = trimmed.substring(0, eq).trim();
                String value = trimmed.substring(eq + 1).trim();
                if (value.length() >= 2 && (value.startsWith("\"") && value.endsWith("\"")
                        || value.startsWith("'") && value.endsWith("'"))) {
                    value = value.substring(1, value.length() - 1);
                }
                if (name.matches("[A-Z0-9_]+")) {
                    values.put(name, value);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("读不了 " + file, e);
        }
    }

    private static Path findRepoRoot() {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null && !Files.isRegularFile(dir.resolve("deploy/env.defaults"))) {
            dir = dir.getParent();
        }
        if (dir == null) {
            throw new IllegalStateException("找不到仓库根目录（要有 deploy/env.defaults）。测试要在仓库里运行");
        }
        return dir;
    }

    private static String randomKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }
}
