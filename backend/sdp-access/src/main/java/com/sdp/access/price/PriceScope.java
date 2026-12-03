package com.sdp.access.price;

import com.sdp.common.error.BizException;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * 价格上传范围（DN-71、US-D14 第 3 条）：可按大类、品名、品牌（生产厂家）、仓库限定哪些数据带价格。
 *
 * <p>四个维度各是一份清单，存的都是编码，和上传条件规则用的是同一套（字典下发给 ERP 的那一套）：大类是品类树的大类编码，
 * 品名、品牌是品名编码、品牌编码（也就是主数据标识的十进制写法），仓库是 ERP 自己的仓库编码（上传报文里的 warehouseCode）。清单为空表示这个维度不限；
 * 维度之间是“都要满足”，一个维度里是“在清单里就行”。清单里的值不重复，按字典序排好：换了先后算同一个范围。
 *
 * @param categories 大类编码
 * @param products   品名编码
 * @param mills      品牌编码
 * @param warehouses ERP 的仓库编码
 */
public record PriceScope(List<String> categories, List<String> products, List<String> mills,
                         List<String> warehouses) {

    /** 四个维度都不限。 */
    public static final PriceScope UNRESTRICTED = new PriceScope(List.of(), List.of(), List.of(), List.of());

    /** 大类最多选多少个。 */
    public static final int MAX_CATEGORIES = 50;

    /** 品名、品牌、仓库各最多选多少个。 */
    public static final int MAX_VALUES = 100;

    /** 一个值最长多少个字符。 */
    public static final int MAX_VALUE_LENGTH = 64;

    private static final Pattern CATEGORY_CODE = Pattern.compile("[A-Z][A-Z0-9_]{0,63}");
    private static final Pattern DECIMAL_ID = Pattern.compile("[1-9][0-9]{0,18}");

    public PriceScope {
        categories = List.copyOf(categories);
        products = List.copyOf(products);
        mills = List.copyOf(mills);
        warehouses = List.copyOf(warehouses);
    }

    /**
     * 把请求里给的范围收拾成规整的样子：去掉首尾空白、去重、排序；写法不对、太多、太长的报 3975。
     * 只管写法，大类、品牌在主数据里有没有由 {@link PriceScopeCatalog} 另外核对。
     */
    public static PriceScope normalized(List<String> categories, List<String> products, List<String> mills,
            List<String> warehouses) {
        return new PriceScope(clean(categories, MAX_CATEGORIES, CATEGORY_CODE), clean(products, MAX_VALUES, DECIMAL_ID),
                clean(mills, MAX_VALUES, DECIMAL_ID), clean(warehouses, MAX_VALUES, null));
    }

    private static List<String> clean(List<String> values, int max, Pattern pattern) {
        if (values == null) {
            return List.of();
        }
        TreeSet<String> cleaned = new TreeSet<>();
        for (String value : values) {
            String text = value == null ? "" : value.strip();
            if (text.isEmpty() || text.length() > MAX_VALUE_LENGTH || text.chars().anyMatch(Character::isISOControl)
                    || (pattern != null && !pattern.matcher(text).matches())) {
                throw new BizException(PriceUploadErrorCode.PRICE_UPLOAD_SCOPE_INVALID);
            }
            cleaned.add(text);
        }
        if (cleaned.size() > max) {
            throw new BizException(PriceUploadErrorCode.PRICE_UPLOAD_SCOPE_INVALID);
        }
        return new ArrayList<>(cleaned);
    }

    /** 是不是四个维度都不限。 */
    public boolean unrestricted() {
        return categories.isEmpty() && products.isEmpty() && mills.isEmpty() && warehouses.isEmpty();
    }

    /**
     * 一行数据在不在范围里。四个参数是这一行在各维度上的编码，不知道的给 null。
     * 限定了的维度上不知道这一行是什么，算不在范围里（从严：宁可不收价格）；没限定的维度不知道不要紧。
     */
    public boolean covers(String categoryCode, String productCode, String millCode, String warehouseCode) {
        return within(categories, categoryCode) && within(products, productCode) && within(mills, millCode)
                && within(warehouses, warehouseCode);
    }

    private static boolean within(List<String> allowed, String value) {
        return allowed.isEmpty() || (value != null && allowed.contains(value));
    }
}
