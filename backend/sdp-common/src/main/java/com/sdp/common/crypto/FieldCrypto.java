package com.sdp.common.crypto;

import com.sdp.common.crypto.EnterpriseDataKeyStore.StoredDataKey;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.LongSupplier;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 字段加密：明细库的单价、金额列在应用里加密以后再存（docs/dev/architecture.md 第 3.5 节，SEC-11）。
 *
 * <ul>
 * <li>算法 AES-256-GCM。每个企业有自己的数据密钥，数据密钥用主密钥加密后保存，主密钥通过 {@link MasterKeyPort} 使用。</li>
 * <li>密文和“企业、字段”绑在一起：拿甲企业的密文按乙企业解密、把单价列的密文挪到金额列，都解不开。</li>
 * <li>每次加密用新的随机数，同一个值两次加密的结果不同，从密文看不出两行的价格是否相等。</li>
 * <li>金额编码成固定长度再加密，所有密文一样长（{@link #DECIMAL_CIPHERTEXT_BYTES} 个字节），从长度看不出金额大小。</li>
 * <li>密文开头带格式版本和数据密钥版本，密钥轮换以后旧数据照样能解。</li>
 * </ul>
 *
 * <p>加密后的列不能建索引，不能在 SQL 里比较、求和。列类型用 VARBINARY(64)。
 *
 * <p>这个类不打日志；抛出的异常里没有明文、密钥和密文。调用方也不要把解密出来的价格、金额写进日志。
 */
public final class FieldCrypto {

    /** 一个金额加密后的长度：1 格式版本 + 4 密钥版本 + 12 随机数 + 20 明文 + 16 校验。 */
    public static final int DECIMAL_CIPHERTEXT_BYTES = 53;

    private static final byte FORMAT_VERSION = 1;
    private static final int HEADER_BYTES = 1 + 4;
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final int DATA_KEY_BYTES = 32;
    private static final int UNSCALED_BYTES = 16;
    private static final int DECIMAL_PLAIN_BYTES = 4 + UNSCALED_BYTES;
    private static final int MAX_NEW_KEY_ATTEMPTS = 5;

    private final MasterKeyPort masterKeyPort;
    private final EnterpriseDataKeyStore keyStore;
    private final SecureRandom random = new SecureRandom();
    private final LongSupplier nanoClock;
    private final long latestTtlNanos;
    private final Map<KeyRef, SecretKey> keys;
    private final Map<Long, Latest> latest;

    public FieldCrypto(MasterKeyPort masterKeyPort, EnterpriseDataKeyStore keyStore) {
        this(masterKeyPort, keyStore, 10_000, Duration.ofMinutes(5), System::nanoTime);
    }

    /**
     * @param cacheSize 内存里最多缓存多少个解开的数据密钥
     * @param latestTtl “这个企业当前用哪个版本”缓存多久。密钥轮换以后，其他实例最多这么久以后开始用新版本
     */
    public FieldCrypto(MasterKeyPort masterKeyPort, EnterpriseDataKeyStore keyStore, int cacheSize,
            Duration latestTtl, LongSupplier nanoClock) {
        this.masterKeyPort = masterKeyPort;
        this.keyStore = keyStore;
        this.nanoClock = nanoClock;
        this.latestTtlNanos = latestTtl.toNanos();
        this.keys = Collections.synchronizedMap(new Lru<>(cacheSize));
        this.latest = Collections.synchronizedMap(new Lru<>(cacheSize));
    }

    // ------------------------------------------------------------ 金额、单价

    /**
     * 加密一个价格或金额。
     *
     * @param enterpriseId 这行数据属于哪个企业
     * @param field        是哪个字段，写成 表名.列名，例如 sales_line.unit_price。解密时要给同一个值
     * @param value        null 原样返回 null
     */
    public byte[] encryptDecimal(long enterpriseId, String field, BigDecimal value) {
        if (value == null) {
            return null;
        }
        byte[] plain = encodeDecimal(value);
        try {
            return encrypt(enterpriseId, field, plain);
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }

    /** 解密一个价格或金额。企业或字段对不上、密文被改过时抛 {@link CryptoException}。 */
    public BigDecimal decryptDecimal(long enterpriseId, String field, byte[] ciphertext) {
        if (ciphertext == null) {
            return null;
        }
        byte[] plain = decrypt(enterpriseId, field, ciphertext);
        try {
            if (plain.length != DECIMAL_PLAIN_BYTES) {
                throw new CryptoException("解密失败：内容不是金额");
            }
            ByteBuffer buffer = ByteBuffer.wrap(plain);
            int scale = buffer.getInt();
            byte[] unscaled = new byte[UNSCALED_BYTES];
            buffer.get(unscaled);
            return new BigDecimal(new BigInteger(unscaled), scale);
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }

    // ------------------------------------------------------------ 任意内容

    /** 加密任意内容。密文比明文长 33 个字节。 */
    public byte[] encrypt(long enterpriseId, String field, byte[] plaintext) {
        if (plaintext == null) {
            return null;
        }
        Latest current = latestKey(enterpriseId);
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, current.key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(aad(enterpriseId, field, current.version));
            byte[] encrypted = cipher.doFinal(plaintext);
            return ByteBuffer.allocate(HEADER_BYTES + IV_BYTES + encrypted.length)
                    .put(FORMAT_VERSION).putInt(current.version).put(iv).put(encrypted).array();
        } catch (GeneralSecurityException e) {
            throw new CryptoException("加密失败");
        }
    }

    /** 解密。企业或字段对不上、密文被改过时抛 {@link CryptoException}。 */
    public byte[] decrypt(long enterpriseId, String field, byte[] ciphertext) {
        if (ciphertext == null) {
            return null;
        }
        if (ciphertext.length < HEADER_BYTES + IV_BYTES + TAG_BITS / 8 || ciphertext[0] != FORMAT_VERSION) {
            throw new CryptoException("解密失败：不是本组件加密的内容");
        }
        int version = ByteBuffer.wrap(ciphertext, 1, 4).getInt();
        SecretKey key = key(enterpriseId, version);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, ciphertext, HEADER_BYTES, IV_BYTES));
            cipher.updateAAD(aad(enterpriseId, field, version));
            return cipher.doFinal(ciphertext, HEADER_BYTES + IV_BYTES, ciphertext.length - HEADER_BYTES - IV_BYTES);
        } catch (GeneralSecurityException e) {
            // 不带原因，不带密文
            throw new CryptoException("解密失败：密文被改过，或者不属于这个企业的这个字段");
        }
    }

    // ------------------------------------------------------------ 密钥

    /**
     * 给一个企业换新的数据密钥。之后加密用新版本，以前的密文仍用旧版本解密，不需要重新加密。
     *
     * @return 新的版本号
     */
    public int rotateKey(long enterpriseId) {
        int next = keyStore.findLatest(enterpriseId).map(StoredDataKey::keyVersion).orElse(0) + 1;
        for (int attempt = 0; attempt < MAX_NEW_KEY_ATTEMPTS; attempt++) {
            SecretKey created = create(enterpriseId, next);
            if (created != null) {
                latest.put(enterpriseId, new Latest(next, created, nanoClock.getAsLong()));
                return next;
            }
            next++;
        }
        throw new CryptoException("生成数据密钥失败：一直被别的实例抢先");
    }

    private Latest latestKey(long enterpriseId) {
        Latest cached = latest.get(enterpriseId);
        if (cached != null && nanoClock.getAsLong() - cached.loadedAtNanos < latestTtlNanos) {
            return cached;
        }
        for (int attempt = 0; attempt < MAX_NEW_KEY_ATTEMPTS; attempt++) {
            Optional<StoredDataKey> stored = keyStore.findLatest(enterpriseId);
            Latest loaded;
            if (stored.isPresent()) {
                loaded = new Latest(stored.get().keyVersion(), unwrapAndCache(stored.get()), nanoClock.getAsLong());
            } else {
                // 这个企业第一次加密：生成第 1 版。别的实例同时也在生成时，以先存进去的为准
                SecretKey created = create(enterpriseId, 1);
                if (created == null) {
                    continue;
                }
                loaded = new Latest(1, created, nanoClock.getAsLong());
            }
            latest.put(enterpriseId, loaded);
            return loaded;
        }
        throw new CryptoException("取不到数据密钥");
    }

    private SecretKey key(long enterpriseId, int version) {
        SecretKey cached = keys.get(new KeyRef(enterpriseId, version));
        if (cached != null) {
            return cached;
        }
        StoredDataKey stored = keyStore.find(enterpriseId, version)
                .orElseThrow(() -> new CryptoException("解密失败：这个企业没有第 " + version + " 版数据密钥"));
        return unwrapAndCache(stored);
    }

    /** 生成一个新版本并保存。这个版本已经被别的实例占了时返回 null，生成的密钥作废。 */
    private SecretKey create(long enterpriseId, int version) {
        byte[] raw = new byte[DATA_KEY_BYTES];
        random.nextBytes(raw);
        try {
            MasterKeyPort.WrappedKey wrapped = masterKeyPort.wrap(raw, enterpriseId, version);
            if (!keyStore.insertIfAbsent(new StoredDataKey(enterpriseId, version, wrapped))) {
                return null;
            }
            SecretKey key = new SecretKeySpec(raw, "AES");
            keys.put(new KeyRef(enterpriseId, version), key);
            return key;
        } finally {
            Arrays.fill(raw, (byte) 0);
        }
    }

    private SecretKey unwrapAndCache(StoredDataKey stored) {
        KeyRef ref = new KeyRef(stored.enterpriseId(), stored.keyVersion());
        SecretKey cached = keys.get(ref);
        if (cached != null) {
            return cached;
        }
        byte[] raw = masterKeyPort.unwrap(stored.wrappedKey(), stored.enterpriseId(), stored.keyVersion());
        try {
            if (raw.length != DATA_KEY_BYTES) {
                throw new CryptoException("数据密钥的长度不对");
            }
            SecretKey key = new SecretKeySpec(raw, "AES");
            keys.put(ref, key);
            return key;
        } finally {
            Arrays.fill(raw, (byte) 0);
        }
    }

    private static byte[] aad(long enterpriseId, String field, int keyVersion) {
        if (field == null || field.isBlank()) {
            throw new IllegalArgumentException("要说明是哪个字段（表名.列名）");
        }
        return ("sdp-field|" + FORMAT_VERSION + "|" + enterpriseId + "|" + keyVersion + "|" + field)
                .getBytes(StandardCharsets.UTF_8);
    }

    /** 金额编码成固定的 20 个字节：4 个字节的小数位数，16 个字节的整数部分（补码）。 */
    private static byte[] encodeDecimal(BigDecimal value) {
        byte[] unscaled = value.unscaledValue().toByteArray();
        if (unscaled.length > UNSCALED_BYTES) {
            // 提示里不带数值
            throw new CryptoException("金额的有效数字太多，超过了可加密的范围（约 38 位）");
        }
        byte[] plain = new byte[DECIMAL_PLAIN_BYTES];
        ByteBuffer.wrap(plain).putInt(value.scale());
        int offset = DECIMAL_PLAIN_BYTES - unscaled.length;
        if (value.signum() < 0) {
            Arrays.fill(plain, 4, offset, (byte) 0xFF);
        }
        System.arraycopy(unscaled, 0, plain, offset, unscaled.length);
        Arrays.fill(unscaled, (byte) 0);
        return plain;
    }

    private record KeyRef(long enterpriseId, int version) {
    }

    private record Latest(int version, SecretKey key, long loadedAtNanos) {
    }

    private static final class Lru<K, V> extends LinkedHashMap<K, V> {

        private static final long serialVersionUID = 1L;
        private final int maxSize;

        Lru(int maxSize) {
            super(64, 0.75f, true);
            this.maxSize = Math.max(1, maxSize);
        }

        @Override
        protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
            return size() > maxSize;
        }
    }
}
