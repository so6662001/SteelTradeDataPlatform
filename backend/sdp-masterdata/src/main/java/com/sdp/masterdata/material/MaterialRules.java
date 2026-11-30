package com.sdp.masterdata.material;

import com.sdp.common.error.BizException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 材质牌号、品牌名称和别名的写法规则，都是不碰数据库的纯函数：不合规则就抛出带错误码的异常。
 * 校验和生效用的是同一套；生产厂家与品牌那一边（{@code com.sdp.masterdata.mill.MillRules}）也用这里的词的规则。
 *
 * <p>规则（没有写出处的是〔自行决定〕，在 backend/README.md“材质、生产厂家与品牌”里逐条列了）：
 * <ul>
 *   <li>标准牌号、别名都不能是空的，不超过 {@value #MAX_WORD_LENGTH} 个字符，不带控制字符；
 *       前后的空白去掉，中间连续的空白收成一个空格；</li>
 *   <li>别名归一以后（见 {@link MatchText#normalize}）不能和自己的标准名相同，同一组别名里也不能互相相同；</li>
 *   <li>一个标准值最多 {@value #MAX_ALIASES} 个别名（MD-02 只说“可以有多个”，上限是为了不让一次变更写太多行）；</li>
 *   <li>钢种、执行标准、各标准的对照牌号是给人看的文字，可以为空，不超过 {@value #MAX_WORD_LENGTH} 个字符。</li>
 * </ul>
 */
public final class MaterialRules {

    /** 标准牌号、品牌名称、别名、对照牌号的最大长度，和列的长度一致。 */
    public static final int MAX_WORD_LENGTH = 64;
    public static final int MAX_ALIASES = 200;

    private MaterialRules() {
    }

    /** 标准牌号：整理以后返回。 */
    public static String gradeCode(String code) {
        return word("标准牌号", code);
    }

    /**
     * 一个要参与匹配的词（标准牌号、品牌名称、别名）：整理以后返回。
     *
     * @param label 报错时怎么称呼它
     */
    public static String word(String label, String text) {
        String cleaned = MatchText.clean(text);
        if (cleaned.isEmpty() || MatchText.normalize(cleaned).isEmpty()) {
            throw invalid(label + "不能为空");
        }
        if (cleaned.length() > MAX_WORD_LENGTH) {
            throw invalid(label + "不能超过 " + MAX_WORD_LENGTH + " 个字符");
        }
        if (cleaned.codePoints().anyMatch(Character::isISOControl)) {
            throw invalid(label + "里有不能用的字符");
        }
        return cleaned;
    }

    /**
     * 给人看的可以为空的文字（钢种、执行标准、对照牌号、所属集团这些）：整理以后返回，空的返回 null。
     *
     * @param label 报错时怎么称呼它
     * @param max   最多多少个字符
     */
    public static String optionalText(String label, String text, int max) {
        String cleaned = MatchText.clean(text);
        if (cleaned.isEmpty()) {
            return null;
        }
        if (cleaned.length() > max) {
            throw invalid(label + "不能超过 " + max + " 个字符");
        }
        if (cleaned.codePoints().anyMatch(Character::isISOControl)) {
            throw invalid(label + "里有不能用的字符");
        }
        return cleaned;
    }

    /**
     * 一组别名：逐个整理，核对不和标准名相同、互相不相同、个数不超过上限。
     *
     * @param standardName 这一组别名所属的标准名（标准牌号或品牌名称），已经整理过
     * @return 整理以后的别名，顺序不变
     */
    public static List<String> aliases(String standardName, List<String> aliases) {
        if (aliases.size() > MAX_ALIASES) {
            throw invalid("别名不能超过 " + MAX_ALIASES + " 个");
        }
        String own = MatchText.normalize(standardName);
        Set<String> seen = new LinkedHashSet<>();
        List<String> result = new ArrayList<>(aliases.size());
        for (String alias : aliases) {
            String cleaned = word("别名", alias);
            String norm = MatchText.normalize(cleaned);
            if (norm.equals(own)) {
                throw invalid("别名“" + cleaned + "”和标准名是同一个写法，不用登记");
            }
            if (!seen.add(norm)) {
                throw invalid("别名“" + cleaned + "”重复了");
            }
            result.add(cleaned);
        }
        return result;
    }

    static BizException invalid(String detail) {
        return new BizException(MaterialErrorCode.CHANGE_INVALID, MaterialErrorCode.CHANGE_INVALID.message() + "：" + detail);
    }
}
