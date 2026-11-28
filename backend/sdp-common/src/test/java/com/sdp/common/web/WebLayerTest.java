package com.sdp.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sdp.common.context.RequestContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(classes = TestApp.class)
@AutoConfigureMockMvc
class WebLayerTest {

    private static final String REQUEST_ID_PATTERN = "req-[0-9a-f]{16}";

    @Autowired
    private MockMvc mvc;

    @Test
    void 成功的响应是统一结构_四个字段都在() throws Exception {
        mvc.perform(get("/t/ok"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("成功"))
                .andExpect(jsonPath("$.requestId", matchesPattern(REQUEST_ID_PATTERN)))
                .andExpect(jsonPath("$.data.hello").value("world"))
                .andExpect(jsonPath("$.length()").value(4));
    }

    @Test
    void 追踪号在响应体_响应头_上下文里是同一个() throws Exception {
        MvcResult result = mvc.perform(get("/t/context")).andExpect(status().isOk()).andReturn();
        String header = result.getResponse().getHeader(RequestIdFilter.HEADER);
        assertThat(header).matches(REQUEST_ID_PATTERN);
        assertThat(result.getResponse().getContentAsString())
                .contains("\"requestId\":\"" + header + "\"")
                .contains("\"data\":{")
                .containsOnlyOnce("\"loggedIn\":false");
        mvc.perform(get("/t/context")).andExpect(jsonPath("$.data.requestId").value(
                org.hamcrest.Matchers.not(header)));
    }

    @Test
    void 请求头带了格式正确的追踪号就沿用_格式不对的不用() throws Exception {
        mvc.perform(get("/t/ok").header(RequestIdFilter.HEADER, "req-0123456789abcdef"))
                .andExpect(header().string(RequestIdFilter.HEADER, "req-0123456789abcdef"))
                .andExpect(jsonPath("$.requestId").value("req-0123456789abcdef"));
        mvc.perform(get("/t/ok").header(RequestIdFilter.HEADER, "abc\r\nX-Injected: 1"))
                .andExpect(header().string(RequestIdFilter.HEADER, matchesPattern(REQUEST_ID_PATTERN)))
                .andExpect(header().doesNotExist("X-Injected"));
        mvc.perform(get("/t/ok").header(RequestIdFilter.HEADER, "req-0123456789ABCDEF"))
                .andExpect(header().string(RequestIdFilter.HEADER, not("req-0123456789ABCDEF")));
    }

    @Test
    void 请求结束后上下文被清掉_不会带到下一个请求() throws Exception {
        mvc.perform(get("/t/login-then-leak")).andExpect(status().isOk());
        assertThat(RequestContext.requestId()).isNull();
        assertThat(RequestContext.currentUser()).isEmpty();
        mvc.perform(get("/t/context")).andExpect(jsonPath("$.data.loggedIn").value(false));
    }

    @Test
    void 没有登录访问需要登录的接口_返回1101和401() throws Exception {
        mvc.perform(get("/t/need-login"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(1101))
                .andExpect(jsonPath("$.requestId", matchesPattern(REQUEST_ID_PATTERN)))
                .andExpect(jsonPath("$.data", nullValue()));
    }

    @Test
    void 业务异常按错误码返回() throws Exception {
        mvc.perform(get("/t/biz-error"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(3102))
                .andExpect(jsonPath("$.message").value("当前状态不允许这个操作"));
    }

    @Test
    void 业务异常可以带自己的提示() throws Exception {
        mvc.perform(get("/t/biz-error-custom"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(3101))
                .andExpect(jsonPath("$.message").value("数据池不存在"));
    }

    @Test
    void 平台内部一类的业务异常_对外只用错误码自带的提示() throws Exception {
        mvc.perform(get("/t/internal-biz-error"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value(5002))
                .andExpect(jsonPath("$.message").value("服务暂不可用"))
                .andExpect(content().string(not(containsString("secret-host"))));
    }

    @Test
    void 没预料到的异常只说平台内部错误_不带内部细节() throws Exception {
        mvc.perform(get("/t/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(5001))
                .andExpect(jsonPath("$.message").value("平台内部错误"))
                .andExpect(jsonPath("$.requestId", matchesPattern(REQUEST_ID_PATTERN)))
                .andExpect(content().string(not(containsString("SELECT"))))
                .andExpect(content().string(not(containsString("sdp_detail"))))
                .andExpect(content().string(not(containsString("某某钢贸"))))
                .andExpect(content().string(not(containsString("1280"))))
                .andExpect(content().string(not(containsString("IllegalStateException"))));
    }

    @Test
    void 必填字段缺失_返回2002并指出字段() throws Exception {
        mvc.perform(post("/t/order").contentType(MediaType.APPLICATION_JSON).content("{\"remark\":\"toolong\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(2002))
                .andExpect(jsonPath("$.message", containsString("name")))
                .andExpect(jsonPath("$.message", containsString("qty")))
                .andExpect(jsonPath("$.message", not(containsString("remark"))));
    }

    @Test
    void 字段格式不对_返回2003并指出字段_不回显取值() throws Exception {
        mvc.perform(post("/t/order").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"a\",\"qty\":1,\"remark\":\"secret-remark\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(2003))
                .andExpect(jsonPath("$.message", containsString("remark")))
                .andExpect(content().string(not(containsString("secret-remark"))));
        mvc.perform(post("/t/order").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"a\",\"qty\":\"abc-secret\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(2003))
                .andExpect(jsonPath("$.message", containsString("qty")))
                .andExpect(content().string(not(containsString("abc-secret"))));
        mvc.perform(post("/t/order").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"a\",\"qty\":1,\"bizDate\":\"2026/11/28\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(2003))
                .andExpect(jsonPath("$.message", containsString("bizDate")))
                .andExpect(content().string(not(containsString("2026/11/28"))));
    }

    @Test
    void 请求体不是合法的JSON_返回2004() throws Exception {
        mvc.perform(post("/t/order").contentType(MediaType.APPLICATION_JSON).content("{\"name\": "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(2004));
        mvc.perform(post("/t/order").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(2004));
    }

    @Test
    void 查询参数缺失或格式不对() throws Exception {
        mvc.perform(get("/t/param").param("day", "2026-11-28"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(2002))
                .andExpect(jsonPath("$.message", containsString("page")));
        mvc.perform(get("/t/param").param("page", "x-secret").param("day", "2026-11-28"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(2003))
                .andExpect(jsonPath("$.message", containsString("page")))
                .andExpect(content().string(not(containsString("x-secret"))));
        mvc.perform(get("/t/param").param("page", "0").param("day", "2026-11-28"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(2003))
                .andExpect(jsonPath("$.message", containsString("page")));
    }

    @Test
    void 地址不存在_方法不支持_内容类型不支持_都是统一结构() throws Exception {
        mvc.perform(get("/t/no-such-path"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(2101))
                .andExpect(jsonPath("$.requestId", matchesPattern(REQUEST_ID_PATTERN)));
        mvc.perform(delete("/t/ok"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value(2102));
        mvc.perform(post("/t/order").contentType(MediaType.TEXT_PLAIN).content("x"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value(2103));
    }
}
