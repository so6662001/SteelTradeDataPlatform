package com.sdp.common.notify;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 通知内容的规则（PRD 08 第 8 节的通用规则）：内容不携带单家企业的数量信息，不带价格、金额。
 *
 * <p>做法是从源头收紧，而不是事后在文字里找：
 * <ul>
 *   <li>变量没有数量、金额、价格这几种类型（{@link NotifyVariableType}）；</li>
 *   <li>发布时变量要和事件登记的一个不多、一个不少，每个值按类型检查；名称里出现“数字加计量或货币单位”、带小数的数字也拒绝；</li>
 *   <li>模板里只能用事件登记过的变量，模板的文字里同样不许写“数字加计量或货币单位”。</li>
 * </ul>
 * 这些检查发布方和通知组件用的是同一份，谁来实现发布接口都一样。
 */
public final class NotifyContentRules {

    public static final int MAX_NAME_LENGTH = 64;
    public static final int MAX_TITLE_LENGTH = 120;
    public static final int MAX_BODY_LENGTH = 1000;
    /** 幂等键的写法，和适配端口的幂等键一样。 */
    public static final Pattern DEDUP_KEY = Pattern.compile("[A-Za-z0-9_.:\\-]{1,64}");

    private static final Pattern CODE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.:\\-]{0,63}");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^{}]*)}");
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cntrl}&&[^\\n]]");
    private static final Pattern DECIMAL = Pattern.compile("[0-9]\\.[0-9]");
    /**
     * 数字后面跟着重量单位、货币单位或百分号：5 吨、300元、12.5 万元、80%。
     * 不拦“件、卷、支”这类单位：钢材的品名里常有 Q235卷板 这样的写法，拦了会误伤名称。
     */
    private static final Pattern QUANTITY = Pattern.compile(
            "[0-9０-９][0-9０-９,，.]*\\s*(万吨|千吨|吨|公斤|千克|kg|KG|亿元|万元|元|块钱|％|%)");
    private static final Pattern CURRENCY = Pattern.compile("[¥￥$]\\s*[0-9]");

    private NotifyContentRules() {
    }

    /**
     * 检查发布时给的变量。
     *
     * @return 第一处不合规的说明；都合规为空。说明里不带变量的值
     */
    public static Optional<String> checkVariables(NotifyEvent event, Map<String, String> variables) {
        Set<String> declared = new LinkedHashSet<>();
        for (NotifyVariable variable : event.variables()) {
            declared.add(variable.name());
            String value = variables.get(variable.name());
            if (value == null || value.isBlank()) {
                return Optional.of("缺少变量 " + variable.name());
            }
            Optional<String> problem = checkValue(variable, value);
            if (problem.isPresent()) {
                return problem;
            }
        }
        for (String name : variables.keySet()) {
            if (!declared.contains(name)) {
                return Optional.of("变量 " + name + " 没有在事件 " + event.name() + " 上登记");
            }
        }
        return Optional.empty();
    }

    static Optional<String> checkValue(NotifyVariable variable, String value) {
        String name = variable.name();
        if (!value.equals(value.strip()) || CONTROL.matcher(value).find() || value.indexOf('\n') >= 0) {
            return Optional.of("变量 " + name + " 的值两头有空白或带控制字符");
        }
        if (value.indexOf('{') >= 0 || value.indexOf('}') >= 0) {
            return Optional.of("变量 " + name + " 的值里不能有花括号");
        }
        switch (variable.type()) {
            case WORD:
                return variable.allowed().contains(value) ? Optional.empty()
                        : Optional.of("变量 " + name + " 不是登记的取值之一");
            case NAME:
                if (value.length() > MAX_NAME_LENGTH) {
                    return Optional.of("变量 " + name + " 超过 " + MAX_NAME_LENGTH + " 个字符");
                }
                return looksLikeFigure(value) ? Optional.of("变量 " + name + " 的值像是数量或金额") : Optional.empty();
            case CODE:
                return CODE.matcher(value).matches() ? Optional.empty()
                        : Optional.of("变量 " + name + " 不是编号的写法");
            case DATE:
                try {
                    LocalDate.parse(value);
                    return Optional.empty();
                } catch (DateTimeParseException e) {
                    return Optional.of("变量 " + name + " 不是 2026-11-29 这样的日期");
                }
            case DAYS:
                return value.matches("0|[1-9][0-9]{0,2}") && Integer.parseInt(value) <= 366 ? Optional.empty()
                        : Optional.of("变量 " + name + " 不是 0 到 366 的天数");
            default:
                return Optional.of("变量 " + name + " 的类型不认识");
        }
    }

    /** 这段文字里有没有“数字加计量或货币单位”、带小数的数字。 */
    public static boolean looksLikeFigure(String text) {
        return QUANTITY.matcher(text).find() || CURRENCY.matcher(text).find() || DECIMAL.matcher(text).find();
    }

    /** 模板里用到的变量名，按出现的先后。花括号没有成对时抛 {@link IllegalArgumentException}。 */
    public static List<String> placeholders(String template) {
        List<String> names = new ArrayList<>();
        Matcher matcher = PLACEHOLDER.matcher(template);
        while (matcher.find()) {
            names.add(matcher.group(1));
        }
        String rest = PLACEHOLDER.matcher(template).replaceAll("");
        if (rest.indexOf('{') >= 0 || rest.indexOf('}') >= 0) {
            throw new IllegalArgumentException("花括号没有成对");
        }
        return names;
    }

    /**
     * 检查一段模板文字（标题或正文）。
     *
     * @param maxLength 最长多少个字符
     * @return 不合规时是对应的错误码（{@link NotifyErrorCode#TEMPLATE_UNKNOWN_VARIABLE} 或
     *         {@link NotifyErrorCode#TEMPLATE_CONTENT_REJECTED}）；合规为空
     */
    public static Optional<NotifyErrorCode> checkTemplateText(NotifyEvent event, String template, int maxLength) {
        if (template == null || template.isBlank() || template.length() > maxLength
                || CONTROL.matcher(template).find()) {
            return Optional.of(NotifyErrorCode.TEMPLATE_CONTENT_REJECTED);
        }
        List<String> used;
        try {
            used = placeholders(template);
        } catch (IllegalArgumentException e) {
            return Optional.of(NotifyErrorCode.TEMPLATE_UNKNOWN_VARIABLE);
        }
        Set<String> declared = new LinkedHashSet<>();
        event.variables().forEach(variable -> declared.add(variable.name()));
        if (!declared.containsAll(used)) {
            return Optional.of(NotifyErrorCode.TEMPLATE_UNKNOWN_VARIABLE);
        }
        // 变量的值可能以数字结尾（天数、日期、带型号的名称），所以再把变量当成一个数字看一遍：
        // “{days}吨”“{date}元”这样的写法填进值以后就成了数量、金额
        if (looksLikeFigure(PLACEHOLDER.matcher(template).replaceAll(""))
                || looksLikeFigure(PLACEHOLDER.matcher(template).replaceAll("0"))) {
            return Optional.of(NotifyErrorCode.TEMPLATE_CONTENT_REJECTED);
        }
        return Optional.empty();
    }

    /** 把变量填进模板。模板和变量都应当已经检查过；模板里有、变量里没有的名字原样留着。 */
    public static String render(String template, Map<String, String> variables) {
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String value = variables.get(matcher.group(1));
            matcher.appendReplacement(out, Matcher.quoteReplacement(value == null ? matcher.group() : value));
        }
        matcher.appendTail(out);
        return out.toString();
    }
}
