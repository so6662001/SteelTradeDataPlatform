package com.sdp.disclosure;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 门槛入参的每个字段和参数中心登记的参数一一对应：编码一样，类型对得上，测试里用的默认值就是登记的默认值。
 *
 * <p>内核不能依赖 sdp-common（依赖方向由架构测试看着），所以这里不引用 {@code PlatformParams} 这个类，
 * 而是读它的源文件核对文字。源文件挪了地方、登记的写法变了，这个测试会失败，到时候照新的写法改这里的读法，
 * 不能跳过。
 */
class ParamCodesMatchPlatformParamsTest {

    private static final Path PLATFORM_PARAMS = Path.of("..", "sdp-common", "src", "main", "java",
            "com", "sdp", "common", "params", "PlatformParams.java");

    /** 一个登记的参数：常量名、类型（integer、choice、intList）、默认值的写法、选项。 */
    private record Registered(String constant, String type, String defaultLiteral, List<String> options) {
    }

    private static Map<String, Registered> registered;

    @BeforeAll
    static void readPlatformParams() throws IOException {
        Path file = Path.of(System.getProperty("basedir", System.getProperty("user.dir"))).resolve(PLATFORM_PARAMS);
        assertThat(file).as("参数中心登记参数的源文件").isRegularFile();
        String source = Files.readString(file, StandardCharsets.UTF_8);
        Pattern definition = Pattern.compile(
                "public static final ParamDefinition (\\w+) = ParamDefinition\\.(\\w+)\\(\"([^\"]+)\"(.*?)\\.build\\(\\);",
                Pattern.DOTALL);
        Pattern defaultValue = Pattern.compile("\\.defaultValue\\(([^)]*)\\)");
        Pattern option = Pattern.compile("\\.option\\(\"([^\"]*)\"");
        registered = new LinkedHashMap<>();
        Matcher matcher = definition.matcher(source);
        while (matcher.find()) {
            String body = matcher.group(4);
            Matcher defaultMatcher = defaultValue.matcher(body);
            String defaultLiteral = defaultMatcher.find() ? defaultMatcher.group(1) : null;
            List<String> options = new ArrayList<>();
            Matcher optionMatcher = option.matcher(body);
            while (optionMatcher.find()) {
                options.add(optionMatcher.group(1));
            }
            registered.put(matcher.group(3), new Registered(matcher.group(1), matcher.group(2), defaultLiteral, options));
        }
        // 读法失效（一个也没读出来）要当场发现
        assertThat(registered).as("从 PlatformParams.java 读出来的参数").hasSizeGreaterThan(20);
    }

    private static Registered of(String code) {
        assertThat(registered).as("参数中心登记的参数编码").containsKey(code);
        return registered.get(code);
    }

    @Test
    void nMin() {
        Registered r = of(DisclosureParams.ParamCodes.N_MIN);
        assertThat(r.constant()).isEqualTo("DISCLOSURE_N_MIN");
        assertThat(r.type()).isEqualTo("integer");
        assertThat(r.defaultLiteral()).isEqualTo(String.valueOf(Fixtures.N_MIN));
    }

    @Test
    void k() {
        Registered r = of(DisclosureParams.ParamCodes.K);
        assertThat(r.constant()).isEqualTo("DISCLOSURE_K");
        assertThat(r.type()).isEqualTo("integer");
        assertThat(r.defaultLiteral()).isEqualTo(String.valueOf(Fixtures.K));
    }

    @Test
    void dominance1() {
        Registered r = of(DisclosureParams.ParamCodes.DOMINANCE_1);
        assertThat(r.constant()).isEqualTo("DISCLOSURE_DOMINANCE_1");
        assertThat(r.type()).isEqualTo("integer");
        assertThat(r.defaultLiteral()).isEqualTo(String.valueOf(Fixtures.DOMINANCE_1));
    }

    @Test
    void dominance2() {
        Registered r = of(DisclosureParams.ParamCodes.DOMINANCE_2);
        assertThat(r.constant()).isEqualTo("DISCLOSURE_DOMINANCE_2");
        assertThat(r.type()).isEqualTo("integer");
        assertThat(r.defaultLiteral()).isEqualTo(String.valueOf(Fixtures.DOMINANCE_2));
    }

    @Test
    void tonnageRounding() {
        Registered r = of(DisclosureParams.ParamCodes.TONNAGE_ROUNDING);
        assertThat(r.constant()).isEqualTo("DISCLOSURE_TONNAGE_ROUNDING");
        assertThat(r.type()).isEqualTo("choice");
        assertThat(r.defaultLiteral()).isEqualTo("\"" + Fixtures.TONNAGE_ROUNDING + "\"");
        // 登记的每一个选项内核都认得，取整的单位就是选项的编码
        assertThat(r.options()).containsExactly("1", "10", "100");
        for (String optionCode : r.options()) {
            DisclosureParams params = new DisclosureParams(Fixtures.N_MIN, Fixtures.K, Fixtures.DOMINANCE_1,
                    Fixtures.DOMINANCE_2, optionCode, Fixtures.CONTRIBUTOR_BANDS, Fixtures.K_PRICE,
                    Fixtures.PRICE_DOMINANCE_1, Fixtures.PRICE_DOMINANCE_2);
            assertThat(params.tonnageRoundingRule().step()).isEqualByComparingTo(optionCode);
        }
    }

    @Test
    void contributorBands() {
        Registered r = of(DisclosureParams.ParamCodes.CONTRIBUTOR_BANDS);
        assertThat(r.constant()).isEqualTo("DISCLOSURE_CONTRIBUTOR_BANDS");
        assertThat(r.type()).isEqualTo("intList");
        List<String> expected = Fixtures.CONTRIBUTOR_BANDS.stream().map(String::valueOf).toList();
        assertThat(r.defaultLiteral()).isEqualTo("\"" + String.join(",", expected) + "\"");
    }

    @Test
    void kPrice() {
        Registered r = of(DisclosureParams.ParamCodes.K_PRICE);
        assertThat(r.constant()).isEqualTo("PRICE_K");
        assertThat(r.type()).isEqualTo("integer");
        assertThat(r.defaultLiteral()).isEqualTo(String.valueOf(Fixtures.K_PRICE));
    }

    @Test
    void priceDominance1() {
        Registered r = of(DisclosureParams.ParamCodes.PRICE_DOMINANCE_1);
        assertThat(r.constant()).isEqualTo("PRICE_DOMINANCE_1");
        assertThat(r.type()).isEqualTo("integer");
        assertThat(r.defaultLiteral()).isEqualTo(String.valueOf(Fixtures.PRICE_DOMINANCE_1));
    }

    @Test
    void priceDominance2() {
        Registered r = of(DisclosureParams.ParamCodes.PRICE_DOMINANCE_2);
        assertThat(r.constant()).isEqualTo("PRICE_DOMINANCE_2");
        assertThat(r.type()).isEqualTo("integer");
        assertThat(r.defaultLiteral()).isEqualTo(String.valueOf(Fixtures.PRICE_DOMINANCE_2));
    }

    @Test
    void registeredDefaultsAreAcceptedByTheKernel() {
        // 参数中心登记的默认值整套填进来，内核接受，量和价格的门槛就是这些数
        DisclosureParams params = Fixtures.prdDefaults();
        assertThat(params.volumeThresholds()).isEqualTo(new CellThresholds(5, 50, 80));
        assertThat(params.priceThresholds()).isEqualTo(new CellThresholds(8, 50, 80));
        assertThat(params.tonnageRoundingRule().step()).isEqualByComparingTo("1");
        assertThat(params.bands()).isEqualTo(ContributorBands.of(List.of(5, 10, 20, 50)));
    }

    @Test
    void recordComponentsFollowTheOrderOfTheParamCodes() {
        // 入参的九个字段和九个编码一一对应；字段的顺序和类型定死，照着填不会串位
        assertThat(DisclosureParams.class.getRecordComponents())
                .extracting(component -> component.getName() + ":" + component.getType().getSimpleName())
                .containsExactly("nMin:int", "k:int", "dominance1Percent:int", "dominance2Percent:int",
                        "tonnageRounding:String", "contributorBands:List", "kPrice:int",
                        "priceDominance1Percent:int", "priceDominance2Percent:int");
        assertThat(DisclosureParams.ParamCodes.class.getDeclaredFields())
                .filteredOn(field -> !field.isSynthetic())
                .extracting(Field::getName)
                .containsExactlyInAnyOrder("N_MIN", "K", "DOMINANCE_1", "DOMINANCE_2", "TONNAGE_ROUNDING", "CONTRIBUTOR_BANDS",
                        "K_PRICE", "PRICE_DOMINANCE_1", "PRICE_DOMINANCE_2");
    }
}
