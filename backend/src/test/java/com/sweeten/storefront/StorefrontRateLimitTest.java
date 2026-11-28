package com.sweeten.storefront;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sweeten.support.BaseTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.greaterThan;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 顾客商城接口的限流与数据裁剪（M1）。本类单独开启限流（测试 profile 默认关闭），使用独立的 H2 库；
 * 各用例使用不同的模拟来源 IP 与手机号，互不占用额度。不依赖 Redis（计数在进程内）。
 */
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:storefrontlimit;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1;NON_KEYWORDS=BEGIN,END",
        "app.rate-limit.storefront.enabled=true"})
@DisplayName("顾客商城限流与会员数据裁剪")
class StorefrontRateLimitTest extends BaseTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private ObjectMapper objectMapper;

    private static RequestPostProcessor from(String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    private ResultActions perform(MockHttpServletRequestBuilder builder, String ip) throws Exception {
        return mockMvc.perform(builder.with(from(ip)));
    }

    private void expectLimited(ResultActions actions) throws Exception {
        actions.andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", org.hamcrest.Matchers.matchesPattern("\\d+")))
                .andExpect(jsonPath("$.code").value(429))
                .andExpect(jsonPath("$.msg").value("请求过于频繁，请稍后再试"));
    }

    @Test
    @DisplayName("正常浏览不受影响：菜单、分类、商品详情不限流")
    void normalBrowsingIsNotLimited() throws Exception {
        for (int i = 0; i < 60; i++) {
            perform(get("/mobile/products").param("category", "all"), "10.20.0.1").andExpect(status().isOk());
            perform(get("/mobile/categories"), "10.20.0.1").andExpect(status().isOk());
        }
        perform(get("/mobile/products/1"), "10.20.0.1").andExpect(status().isOk());
    }

    @Test
    @DisplayName("会员资料按手机号限流：同一手机号 1 分钟 10 次，换 IP 也计入；其他手机号不受影响")
    void profileIsLimitedPerPhone() throws Exception {
        String phone = "13711110001";
        for (int i = 0; i < 10; i++) {
            perform(get("/mobile/member/profile").param("phone", phone), "10.20.1.1").andExpect(status().isOk());
        }
        expectLimited(perform(get("/mobile/member/profile").param("phone", phone), "10.20.1.1"));
        expectLimited(perform(get("/mobile/member/profile").param("phone", phone), "10.20.1.2"));
        perform(get("/mobile/member/profile").param("phone", "13711110002"), "10.20.1.3").andExpect(status().isOk());
    }

    @Test
    @DisplayName("会员资料按 IP 限流：同一来源逐个手机号枚举，第 21 次被拒")
    void profileEnumerationFromOneSourceIsLimited() throws Exception {
        for (int i = 0; i < 20; i++) {
            perform(get("/mobile/member/profile").param("phone", "1372222" + String.format("%04d", i)), "10.20.2.1")
                    .andExpect(status().isOk());
        }
        expectLimited(perform(get("/mobile/member/profile").param("phone", "13722229999"), "10.20.2.1"));
    }

    @Test
    @DisplayName("伪造 X-Forwarded-For 绕不过 IP 限流（默认不信任 XFF）")
    void spoofedForwardedForDoesNotBypassIpLimit() throws Exception {
        for (int i = 0; i < 20; i++) {
            perform(get("/mobile/member/profile").param("phone", "1373333" + String.format("%04d", i))
                    .header("X-Forwarded-For", "203.0.113." + i), "10.20.3.1").andExpect(status().isOk());
        }
        expectLimited(perform(get("/mobile/member/profile").param("phone", "13733339999")
                .header("X-Forwarded-For", "203.0.113.200"), "10.20.3.1"));
    }

    @Test
    @DisplayName("查单只对失败计数：批量刷新本人订单不受影响；同一手机号猜错 10 次后，连正确的订单号也暂时查不了")
    void orderLookupLimitsFailedAttemptsOnly() throws Exception {
        // data.sql：订单 DS20240601001 的下单手机号为 13900000001
        for (int i = 0; i < 40; i++) {
            perform(get("/mobile/orders/DS20240601001").param("phone", "13900000001"), "10.20.4.1")
                    .andExpect(status().isOk());
        }
        for (int i = 0; i < 10; i++) {
            perform(get("/mobile/orders/DS2024060100" + (i + 2) + "9").param("phone", "13900000001"), "10.20.4.2")
                    .andExpect(status().isNotFound());
        }
        expectLimited(perform(get("/mobile/orders/DS20240601001").param("phone", "13900000001"), "10.20.4.3"));
    }

    @Test
    @DisplayName("下单按手机号限流：同一手机号 10 分钟内第 6 单被拒，且不扣库存、不落单")
    void checkoutIsLimitedPerPhone() throws Exception {
        String phone = "13744440001";
        String body = objectMapper.writeValueAsString(Map.of(
                "customerName", "限流测试", "phone", phone, "address", "测试路 9 号", "totalAmount", 28.0,
                "items", List.of(Map.of("productId", 3, "productName", "抹茶拿铁", "price", 28.0, "qty", 1))));
        for (int i = 0; i < 5; i++) {
            perform(post("/mobile/orders").contentType(MediaType.APPLICATION_JSON).content(body), "10.20.5.1")
                    .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(1));
        }
        int stockBefore = jdbcTemplate.queryForObject("select stock from dessert where id = 3", Integer.class);
        int ordersBefore = jdbcTemplate.queryForObject("select count(*) from orders where phone = ?", Integer.class, phone);
        expectLimited(perform(post("/mobile/orders").contentType(MediaType.APPLICATION_JSON).content(body), "10.20.5.2"));
        assertEquals(stockBefore, jdbcTemplate.queryForObject("select stock from dessert where id = 3", Integer.class));
        assertEquals(ordersBefore, jdbcTemplate.queryForObject("select count(*) from orders where phone = ?", Integer.class, phone));
    }

    @Test
    @DisplayName("积分兑换按手机号限流：同一手机号 1 分钟第 6 次被拒")
    void redeemIsLimitedPerPhone() throws Exception {
        String body = objectMapper.writeValueAsString(Map.of("memberId", 999, "templateId", 2, "phone", "13755550001"));
        for (int i = 0; i < 5; i++) {
            perform(post("/mobile/member/redeem").contentType(MediaType.APPLICATION_JSON).content(body), "10.20.6.1")
                    .andExpect(status().isOk());
        }
        expectLimited(perform(post("/mobile/member/redeem").contentType(MediaType.APPLICATION_JSON).content(body), "10.20.6.1"));
    }

    @Test
    @DisplayName("手机号格式不对 → 400 或业务错误（不查库、不产生手机号计数键）")
    void malformedPhoneIsRejected() throws Exception {
        perform(get("/mobile/member/profile").param("phone", "not-a-phone"), "10.20.7.1").andExpect(status().isBadRequest());
        perform(get("/mobile/orders/DS20240601001").param("phone", "123"), "10.20.7.1").andExpect(status().isBadRequest());
        String badRedeem = objectMapper.writeValueAsString(Map.of("memberId", 1, "templateId", 2, "phone", "bad-phone"));
        perform(post("/mobile/member/redeem").contentType(MediaType.APPLICATION_JSON).content(badRedeem), "10.20.7.1")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }

    @Test
    @DisplayName("会员券与积分流水按手机号限流：换 IP 枚举自增 memberId 同样在第 16 次被拒")
    void memberDetailEndpointsLimitPerPhoneAcrossIps() throws Exception {
        String phone = "13777770001";
        for (int i = 0; i < 15; i++) {
            perform(get("/mobile/member/coupons").param("memberId", String.valueOf(i + 1)).param("phone", phone),
                    "10.20.9." + (i + 1)).andExpect(status().isNotFound());
        }
        expectLimited(perform(get("/mobile/member/coupons").param("memberId", "99").param("phone", phone), "10.20.9.99"));
        expectLimited(perform(get("/mobile/member/points-log").param("memberId", "99").param("phone", phone), "10.20.9.100"));
    }

    @Test
    @DisplayName("会员资料只返回页面所需字段：姓名脱敏，不返回生日 / 累计消费 / 累计积分 / 注册时间，积分说明里的订单号只留尾号")
    void profileResponseIsMinimized() throws Exception {
        jdbcTemplate.update("insert into member (name, phone, level, points, total_points, growth, total_spent, order_count, birthday, registered_at) "
                + "values ('林晚晴', '13766660001', 1, 320, 1200, 1500, 2888.00, 9, '1995-05-20', CURRENT_TIMESTAMP)");
        Integer memberId = jdbcTemplate.queryForObject("select id from member where phone = '13766660001'", Integer.class);
        jdbcTemplate.update("insert into points_log (member_id, type, points, balance, reason, related_id, created_at) "
                + "values (?, 1, 128, 320, '消费积分 · 订单 DS20261101093015123456', 77, CURRENT_TIMESTAMP)", memberId);
        jdbcTemplate.update("insert into member_coupon (member_id, template_id, status, acquired_at, expire_at) "
                + "values (?, 1, 1, CURRENT_TIMESTAMP, DATEADD('DAY', 30, CURRENT_TIMESTAMP))", memberId);

        perform(get("/mobile/member/profile").param("phone", "13766660001"), "10.20.8.1")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.exists").value(true))
                .andExpect(jsonPath("$.data.member.id").value(memberId))
                .andExpect(jsonPath("$.data.member.name").value("林**"))
                .andExpect(jsonPath("$.data.member.phone").value("13766660001"))
                .andExpect(jsonPath("$.data.member.points").value(320))
                .andExpect(jsonPath("$.data.member.growth").value(1500))
                .andExpect(jsonPath("$.data.member.orderCount").value(9))
                .andExpect(jsonPath("$.data.member.birthday").doesNotExist())
                .andExpect(jsonPath("$.data.member.totalSpent").doesNotExist())
                .andExpect(jsonPath("$.data.member.totalPoints").doesNotExist())
                .andExpect(jsonPath("$.data.member.registeredAt").doesNotExist())
                .andExpect(jsonPath("$.data.levelName").value("银卡会员"))
                .andExpect(jsonPath("$.data.recentPointsLog[0].reason").value("消费积分 · 订单 DS****3456"))
                .andExpect(jsonPath("$.data.recentPointsLog[0].points").value(128))
                .andExpect(jsonPath("$.data.recentPointsLog[0].balance").doesNotExist())
                .andExpect(jsonPath("$.data.recentPointsLog[0].relatedId").doesNotExist())
                .andExpect(jsonPath("$.data.recentPointsLog[0].memberId").doesNotExist())
                .andExpect(jsonPath("$.data.coupons[0].couponName").value("新人满30减5"))
                .andExpect(jsonPath("$.data.coupons[0].expireAt").exists())
                .andExpect(jsonPath("$.data.coupons[0].memberId").doesNotExist())
                .andExpect(jsonPath("$.data.coupons[0].templateId").doesNotExist())
                .andExpect(jsonPath("$.data.coupons[0].orderId").doesNotExist());

        // 会员券 / 积分流水接口（需会员 ID + 手机号）同样只返回裁剪后的字段
        perform(get("/mobile/member/points-log").param("memberId", String.valueOf(memberId)).param("phone", "13766660001"), "10.20.8.1")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].reason").value("消费积分 · 订单 DS****3456"))
                .andExpect(jsonPath("$.data[0].balance").doesNotExist());
        perform(get("/mobile/member/coupons").param("memberId", String.valueOf(memberId)).param("phone", "13766660001"), "10.20.8.1")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()", greaterThan(0)))
                .andExpect(jsonPath("$.data[0].memberId").doesNotExist());
    }
}
