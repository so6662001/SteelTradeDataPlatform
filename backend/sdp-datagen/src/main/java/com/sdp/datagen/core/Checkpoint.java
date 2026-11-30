package com.sdp.datagen.core;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * 断点：这一次造数用的档位、种子、基准日期，以及每个域已经造完了哪些单元。
 * 造到一半断了，再跑一次会读它，只补没造完的单元；种子和基准日期也沿用它记下的，所以隔天接着造，数据还是同一批。
 *
 * <p>存成一个几行的文本文件。它只是为了少做重复的工作：文件丢了、记少了都不要紧，
 * 重新造的单元写的是同一批主键，已经有的行会被跳过。
 */
public final class Checkpoint {

    private static final String DONE_PREFIX = "done.";

    private final String profile;
    private final long seed;
    private final LocalDate asOf;
    private final Map<String, BitSet> done = new TreeMap<>();

    public Checkpoint(String profile, long seed, LocalDate asOf) {
        this.profile = profile;
        this.seed = seed;
        this.asOf = asOf;
    }

    public String profile() {
        return profile;
    }

    public long seed() {
        return seed;
    }

    public LocalDate asOf() {
        return asOf;
    }

    public synchronized boolean isDone(String domain, int unit) {
        BitSet units = done.get(domain);
        return units != null && units.get(unit);
    }

    public synchronized void markDone(String domain, int unit) {
        done.computeIfAbsent(domain, key -> new BitSet()).set(unit);
    }

    /** 这个域已经造完了多少个单元。 */
    public synchronized int doneUnits(String domain) {
        BitSet units = done.get(domain);
        return units == null ? 0 : units.cardinality();
    }

    /** 读断点文件。文件不存在返回空。 */
    public static Optional<Checkpoint> read(Path file) {
        if (!Files.exists(file)) {
            return Optional.empty();
        }
        try {
            return Optional.of(parse(Files.readAllLines(file, StandardCharsets.UTF_8)));
        } catch (IOException e) {
            throw new UncheckedIOException("读不了断点文件 " + file, e);
        } catch (RuntimeException e) {
            throw new IllegalStateException("断点文件 " + file + " 的内容看不懂。确认库里的造数数据不要了，"
                    + "就先执行清理（clean），它会把这个文件一起删掉", e);
        }
    }

    /** 写断点文件。先写到旁边的临时文件再改名，写到一半断电也不会留下半个文件。 */
    public void write(Path file) {
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(temp, lines(), StandardCharsets.UTF_8);
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException("写不了断点文件 " + file, e);
        }
    }

    public static void delete(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            throw new UncheckedIOException("删不掉断点文件 " + file, e);
        }
    }

    synchronized List<String> lines() {
        List<String> lines = new ArrayList<>();
        lines.add("# 造数工具的断点文件，见 backend/README.md 的“测试数据生成器”一节。不要手工改");
        lines.add("profile=" + profile);
        lines.add("seed=" + seed);
        lines.add("asOf=" + asOf);
        done.forEach((domain, units) -> lines.add(DONE_PREFIX + domain + "=" + ranges(units)));
        return lines;
    }

    static Checkpoint parse(List<String> lines) {
        Map<String, String> values = new TreeMap<>();
        for (String line : lines) {
            String text = line.strip();
            if (text.isEmpty() || text.startsWith("#")) {
                continue;
            }
            int eq = text.indexOf('=');
            if (eq <= 0) {
                throw new IllegalArgumentException("这一行不是“名字=值”：" + text);
            }
            values.put(text.substring(0, eq), text.substring(eq + 1));
        }
        String profile = values.get("profile");
        if (profile == null || profile.isBlank()) {
            throw new IllegalArgumentException("没有 profile");
        }
        Checkpoint checkpoint = new Checkpoint(profile, Long.parseLong(values.get("seed")),
                LocalDate.parse(values.get("asOf")));
        values.forEach((key, value) -> {
            if (key.startsWith(DONE_PREFIX)) {
                checkpoint.done.put(key.substring(DONE_PREFIX.length()), parseRanges(value));
            }
        });
        return checkpoint;
    }

    /** 写成“0-5,7,9-12”这样：造完的单元多半是连着的，这样写几百万个单元也只有几个字。 */
    static String ranges(BitSet units) {
        StringBuilder out = new StringBuilder();
        for (int from = units.nextSetBit(0); from >= 0;) {
            int to = units.nextClearBit(from) - 1;
            if (out.length() > 0) {
                out.append(',');
            }
            out.append(from);
            if (to > from) {
                out.append('-').append(to);
            }
            from = units.nextSetBit(to + 1);
        }
        return out.toString();
    }

    static BitSet parseRanges(String text) {
        BitSet units = new BitSet();
        if (text.isBlank()) {
            return units;
        }
        for (String part : text.split(",")) {
            int dash = part.indexOf('-');
            if (dash < 0) {
                units.set(Integer.parseInt(part.strip()));
            } else {
                units.set(Integer.parseInt(part.substring(0, dash).strip()),
                        Integer.parseInt(part.substring(dash + 1).strip()) + 1);
            }
        }
        return units;
    }
}
