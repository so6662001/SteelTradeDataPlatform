package com.sdp.common.params;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** 测试里读仓库里的文件（PRD、README）：从当前目录往上找到仓库的根。 */
final class ParamRepoFiles {

    private ParamRepoFiles() {
    }

    static String read(String relativePath) {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null && !(Files.isDirectory(dir.resolve("docs/prd")) && Files.isDirectory(dir.resolve("backend")))) {
            dir = dir.getParent();
        }
        if (dir == null) {
            throw new IllegalStateException("找不到仓库的根目录（要有 docs/prd 和 backend）");
        }
        try {
            return Files.readString(dir.resolve(relativePath), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("读不了 " + relativePath, e);
        }
    }
}
