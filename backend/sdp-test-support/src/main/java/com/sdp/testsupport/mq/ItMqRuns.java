package com.sdp.testsupport.mq;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 每个测试进程一个记号，接在测试用的主题名、消费组名后面，让每次运行用的名字都不同。
 *
 * <p>为什么要这样：消息服务异常重启以后，会把提交日志里已经删掉的主题的旧消息重新分发出来。名字固定的话，
 * 下一次建同名主题就取到前几次运行发的消息。
 *
 * <p>记号形如 R261201063512K7Q：字母 R，UTC 的年月日时分秒各两位，再加三位随机的大写字母或数字。
 *
 * <p>每个测试进程在一个目录下有一个记录文件，进程活着的时候一直锁着它，里面一行一个用过的名字。
 * 进程没了（跑完了，或者被强杀了）锁自然就没了，下一个测试进程看到没人锁着的记录文件，就知道里面的名字可以放心删。
 * 还锁着的是别人正在跑的，不动。
 */
final class ItMqRuns implements AutoCloseable {

    private static final Pattern TAGGED = Pattern.compile("(?:GID_)?IT_[A-Za-z0-9_]*_(R\\d{12}[A-Z0-9]{3})");
    private static final Pattern TAG = Pattern.compile("R(\\d{12})[A-Z0-9]{3}");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyMMddHHmmss");
    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    private static final int RANDOM_LENGTH = 3;
    private static final int OPEN_ATTEMPTS = 20;
    private static final String FILE_PREFIX = "run-";
    private static final String FILE_SUFFIX = ".txt";

    private final Path dir;
    private final String tag;
    private final FileChannel channel;
    private final FileLock lock;
    private final Set<String> recorded = new LinkedHashSet<>();

    private ItMqRuns(Path dir, String tag, FileChannel channel, FileLock lock) {
        this.dir = dir;
        this.tag = tag;
        this.channel = channel;
        this.lock = lock;
    }

    /** 给这个测试进程起一个记号，在 dir 下建它的记录文件并锁住。 */
    static ItMqRuns open(Path dir, Instant now) {
        try {
            Files.createDirectories(dir);
            for (int attempt = 0; attempt < OPEN_ATTEMPTS; attempt++) {
                String tag = newTag(now);
                Path file = fileOf(dir, tag);
                FileChannel channel;
                try {
                    channel = FileChannel.open(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                } catch (FileAlreadyExistsException e) {
                    continue;
                }
                FileLock lock = channel.tryLock();
                // 刚建出来还没锁上的一瞬间，可能被别的进程当成没人要的文件删掉：那就换一个记号重来
                if (lock != null && Files.exists(file)) {
                    return new ItMqRuns(dir, tag, channel, lock);
                }
                channel.close();
            }
            throw new IllegalStateException("在 " + dir + " 下试了 " + OPEN_ATTEMPTS + " 次都没有建成测试进程的记录文件");
        } catch (IOException e) {
            throw new UncheckedIOException("在 " + dir + " 下建不了测试进程的记录文件", e);
        }
    }

    String tag() {
        return tag;
    }

    /** 记下这个测试进程用了这个名字。返回名字本身。 */
    synchronized String record(String name) {
        if (recorded.add(name)) {
            try {
                channel.write(ByteBuffer.wrap((name + "\n").getBytes(StandardCharsets.UTF_8)));
                channel.force(false);
            } catch (IOException e) {
                throw new UncheckedIOException("写不进测试进程的记录文件", e);
            }
        }
        return name;
    }

    /** 这个记号有没有记录文件（不管它的进程还在不在）。 */
    boolean hasRecord(String otherTag) {
        return Files.exists(fileOf(dir, otherTag));
    }

    /**
     * 进程已经不在了的那些记录。每一条在处理期间由调用的一方锁着，别的测试进程不会同时处理它；
     * 用完要关，名字都删掉以后调 {@link DeadRun#forget()} 把记录文件删掉。
     */
    List<DeadRun> deadRuns() {
        List<DeadRun> dead = new ArrayList<>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, FILE_PREFIX + "*" + FILE_SUFFIX)) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                String otherTag = name.substring(FILE_PREFIX.length(), name.length() - FILE_SUFFIX.length());
                if (otherTag.equals(tag) || !TAG.matcher(otherTag).matches()) {
                    continue;
                }
                DeadRun run = lockIfDead(file, otherTag);
                if (run != null) {
                    dead.add(run);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("读不了 " + dir + " 下的测试进程记录", e);
        }
        return dead;
    }

    private static DeadRun lockIfDead(Path file, String otherTag) throws IOException {
        FileChannel other;
        try {
            other = FileChannel.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE);
        } catch (NoSuchFileException e) {
            return null;
        }
        FileLock otherLock;
        try {
            otherLock = other.tryLock();
        } catch (OverlappingFileLockException e) {
            otherLock = null;
        }
        if (otherLock == null) {
            other.close();
            return null;
        }
        List<String> names = new ArrayList<>();
        ByteBuffer content = ByteBuffer.allocate((int) Math.min(other.size(), 1 << 20));
        while (content.hasRemaining() && other.read(content) > 0) {
            // 读到文件末尾为止
        }
        for (String line : new String(content.array(), 0, content.position(), StandardCharsets.UTF_8).split("\n")) {
            // 只认以这个记号结尾的名字：文件被人改过也删不到别的主题
            if (tagOf(line).filter(otherTag::equals).isPresent()) {
                names.add(line);
            }
        }
        return new DeadRun(otherTag, List.copyOf(names), file, other, otherLock);
    }

    /** 放开锁。记录文件留着，下一个测试进程会照着它把这个进程用过的名字再删一遍。 */
    @Override
    public synchronized void close() {
        try {
            if (lock.isValid()) {
                lock.release();
            }
            channel.close();
        } catch (IOException e) {
            throw new UncheckedIOException("关不了测试进程的记录文件", e);
        }
    }

    /** 名字结尾的记号。不是这里起的名字返回空。 */
    static Optional<String> tagOf(String name) {
        Matcher matcher = TAGGED.matcher(name);
        return matcher.matches() ? Optional.of(matcher.group(1)) : Optional.empty();
    }

    /** 记号里写的时间：那个测试进程是什么时候起的记号。 */
    static Instant startedAt(String tag) {
        Matcher matcher = TAG.matcher(tag);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("不是测试进程的记号：" + tag);
        }
        return LocalDateTime.parse(matcher.group(1), STAMP).toInstant(ZoneOffset.UTC);
    }

    static String newTag(Instant now) {
        StringBuilder tag = new StringBuilder("R").append(STAMP.format(LocalDateTime.ofInstant(now, ZoneOffset.UTC)));
        for (int i = 0; i < RANDOM_LENGTH; i++) {
            tag.append(ALPHABET.charAt(ThreadLocalRandom.current().nextInt(ALPHABET.length())));
        }
        return tag.toString();
    }

    private static Path fileOf(Path dir, String tag) {
        return dir.resolve(FILE_PREFIX + tag + FILE_SUFFIX);
    }

    /** 一个已经不在了的测试进程留下的记录。 */
    static final class DeadRun implements AutoCloseable {

        private final String tag;
        private final List<String> names;
        private final Path file;
        private final FileChannel channel;
        private final FileLock lock;

        private DeadRun(String tag, List<String> names, Path file, FileChannel channel, FileLock lock) {
            this.tag = tag;
            this.names = names;
            this.file = file;
            this.channel = channel;
            this.lock = lock;
        }

        String tag() {
            return tag;
        }

        /** 那个进程用过的主题名、消费组名。 */
        List<String> names() {
            return names;
        }

        /** 名字都删掉了，记录文件不用留了。 */
        void forget() {
            try {
                Files.deleteIfExists(file);
            } catch (IOException e) {
                throw new UncheckedIOException("删不掉测试进程的记录文件 " + file, e);
            }
        }

        @Override
        public void close() {
            try {
                if (lock.isValid()) {
                    lock.release();
                }
                channel.close();
            } catch (IOException e) {
                throw new UncheckedIOException("关不了测试进程的记录文件 " + file, e);
            }
        }
    }
}
