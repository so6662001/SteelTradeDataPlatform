package com.sdp.enterprise;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 测试里读仓库里的文件（PRD、迁移脚本、种子脚本）。不依赖测试环境，单元测试也能用。
 */
public final class RepoFiles {

    private RepoFiles() {
    }

    /** 仓库根目录：从当前目录往上找，找到同时有 docs/prd 和 deploy 的那一层。 */
    public static Path root() {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null) {
            if (Files.isDirectory(dir.resolve("docs/prd")) && Files.isDirectory(dir.resolve("deploy"))) {
                return dir;
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException("找不到仓库根目录");
    }

    public static String read(String relativePath) {
        try {
            return Files.readString(root().resolve(relativePath), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
