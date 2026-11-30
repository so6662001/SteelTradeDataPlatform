package com.sdp.testsupport.seed;

import com.sdp.common.app.SdpDatabase;
import com.sdp.testsupport.env.SdpTestEnv;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * 要读种子数据的集成测试，在读之前照种子脚本把缺的行补回来。
 *
 * <p>只能用在“已有的行不动”的种子脚本上（整个脚本只有 {@code INSERT IGNORE}）：环境里本来就齐的时候什么都不改，
 * 测试时改过的行也不会被冲回去。测试环境是几份代码共用的，别的测试清理数据时删过头，种子行就会少；
 * 靠这一步，读种子的测试不用指望别人没动过它们。脚本里有别的写法的语句一律不执行，直接报错。
 */
public final class SeedScripts {

    /** 种子企业的厂家资格。标识都在 {@link #MILL_QUALIFICATION_FIRST_ID} 到 {@link #MILL_QUALIFICATION_LAST_ID} 里。 */
    public static final String MILL_QUALIFICATION = "deploy/seed/tidb/40-mill-qualification.sql";
    public static final long MILL_QUALIFICATION_FIRST_ID = 9_410_001L;
    public static final long MILL_QUALIFICATION_LAST_ID = 9_419_999L;

    private SeedScripts() {
    }

    /** 照脚本补缺的行。path 相对仓库根目录；用测试环境的管理员账号连业务库。 */
    public static void ensure(String path) {
        SdpTestEnv env = SdpTestEnv.get();
        String text;
        try {
            text = Files.readString(env.repoRoot().resolve(path), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String account = env.tidbAdminAccount();
        try (Connection connection = DriverManager.getConnection(env.tidbUrl(SdpDatabase.BIZ), account,
                env.tidbPassword(account)); Statement statement = connection.createStatement()) {
            for (String sql : text.replaceAll("(?m)^\\s*--.*$", "").split(";")) {
                if (sql.isBlank()) {
                    continue;
                }
                if (!sql.trim().startsWith("INSERT IGNORE INTO ")) {
                    throw new IllegalStateException(path + " 里有不是 INSERT IGNORE 的语句，不能拿来补种子行");
                }
                statement.executeUpdate(sql.trim());
            }
        } catch (SQLException e) {
            throw new IllegalStateException("补种子行失败：" + path, e);
        }
    }
}
