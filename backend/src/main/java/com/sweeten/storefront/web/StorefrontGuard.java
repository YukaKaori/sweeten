package com.sweeten.storefront.web;

import com.sweeten.common.exception.TooManyRequestsException;
import com.sweeten.common.web.ClientIpResolver;
import com.sweeten.common.web.RateLimiter;
import com.sweeten.common.web.RateLimiter.Rule;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 顾客商城公开接口（/mobile/**）的限流闸门：按来源 IP 与手机号两个维度计数。
 * <p>
 * 顾客目前没有登录体系（M2 才接入身份认证），会员与订单只凭手机号识别，限流是防枚举、防刷单的主要手段：
 * <ul>
 *   <li><b>IP 维度</b>：挡住单一来源的批量枚举。阈值按"同一出口 IP 后面可能有多位顾客"（运营商 NAT）放宽；</li>
 *   <li><b>手机号维度</b>：挡住针对某个手机号的分布式尝试（换 IP 也会被计入）。窗口较短，
 *       即使有人故意刷某位顾客的手机号，该顾客最多短时间内查不了资料 / 订单，不会长期被锁；</li>
 *   <li><b>查单只对失败计数</b>：「我的订单」一次会刷新最多 30 笔本人订单，成功的查询不应耗尽额度；
 *       订单号与手机号不匹配（猜订单号）才计入失败次数。</li>
 * </ul>
 * 计数在进程内（{@link RateLimiter}），只适用于单实例部署；多实例需改为共享存储，见 docs/DEPLOYMENT.md。
 * 测试 profile 关闭（app.rate-limit.storefront.enabled=false），由专门的限流测试开启验证。
 */
@Slf4j
@Component
public class StorefrontGuard {

    /** 会员资料：输入手机号即可查询，最容易被用来枚举 */
    static final Rule PROFILE_PER_IP = new Rule("storefront:profile:ip", 20, Duration.ofMinutes(1));
    static final Rule PROFILE_PER_IP_HOURLY = new Rule("storefront:profile:ip:hour", 200, Duration.ofHours(1));
    static final Rule PROFILE_PER_PHONE = new Rule("storefront:profile:phone", 10, Duration.ofMinutes(1));

    /** 会员券 / 积分流水（需会员 ID + 手机号同时匹配；同时按手机号限流，防换 IP 枚举自增 memberId） */
    static final Rule MEMBER_DETAIL_PER_IP = new Rule("storefront:member-detail:ip", 30, Duration.ofMinutes(1));
    static final Rule MEMBER_DETAIL_PER_PHONE = new Rule("storefront:member-detail:phone", 15, Duration.ofMinutes(1));

    /** 积分兑换（写操作） */
    static final Rule REDEEM_PER_IP = new Rule("storefront:redeem:ip", 10, Duration.ofMinutes(1));
    static final Rule REDEEM_PER_PHONE = new Rule("storefront:redeem:phone", 5, Duration.ofMinutes(1));

    /** 查单：总量上限宽松（「我的订单」批量刷新），失败次数严格（猜订单号） */
    static final Rule ORDER_LOOKUP_PER_IP = new Rule("storefront:order-lookup:ip", 120, Duration.ofMinutes(1));
    static final Rule ORDER_LOOKUP_FAILURE_PER_IP = new Rule("storefront:order-lookup-fail:ip", 30, Duration.ofMinutes(10));
    static final Rule ORDER_LOOKUP_FAILURE_PER_PHONE = new Rule("storefront:order-lookup-fail:phone", 10, Duration.ofMinutes(10));

    /** 下单：尚未接入在线支付，批量刷单会直接占满库存 */
    static final Rule CHECKOUT_PER_IP = new Rule("storefront:checkout:ip", 10, Duration.ofMinutes(1));
    static final Rule CHECKOUT_PER_IP_HOURLY = new Rule("storefront:checkout:ip:hour", 60, Duration.ofHours(1));
    static final Rule CHECKOUT_PER_PHONE = new Rule("storefront:checkout:phone", 5, Duration.ofMinutes(10));

    private final RateLimiter rateLimiter;
    private final ClientIpResolver clientIpResolver;
    private final boolean enabled;

    public StorefrontGuard(RateLimiter rateLimiter, ClientIpResolver clientIpResolver,
                           @Value("${app.rate-limit.storefront.enabled:true}") boolean enabled) {
        this.rateLimiter = rateLimiter;
        this.clientIpResolver = clientIpResolver;
        this.enabled = enabled;
        if (!enabled) {
            log.warn("顾客商城接口限流已关闭（app.rate-limit.storefront.enabled=false），仅应出现在测试环境");
        }
    }

    /** 按来源 IP 计一次；任一规则超限即拒绝 */
    public void acquireByIp(HttpServletRequest request, Rule... rules) {
        if (enabled) {
            acquire(clientIpResolver.resolve(request), rules);
        }
    }

    /** 按手机号计一次；任一规则超限即拒绝 */
    public void acquireByPhone(String phone, Rule... rules) {
        if (enabled) {
            acquire(normalize(phone), rules);
        }
    }

    /** 查单前：该 IP 或该手机号的失败次数已达上限则拒绝（不计数） */
    public void ensureLookupNotBlocked(HttpServletRequest request, String phone) {
        if (!enabled) {
            return;
        }
        reject(rateLimiter.peek(ORDER_LOOKUP_FAILURE_PER_IP, clientIpResolver.resolve(request)));
        reject(rateLimiter.peek(ORDER_LOOKUP_FAILURE_PER_PHONE, normalize(phone)));
    }

    /** 查单失败（订单号与手机号不匹配）后计入失败次数 */
    public void recordLookupFailure(HttpServletRequest request, String phone) {
        if (enabled) {
            rateLimiter.record(ORDER_LOOKUP_FAILURE_PER_IP, clientIpResolver.resolve(request));
            rateLimiter.record(ORDER_LOOKUP_FAILURE_PER_PHONE, normalize(phone));
        }
    }

    private void acquire(String key, Rule... rules) {
        for (Rule rule : rules) {
            reject(rateLimiter.tryAcquire(rule, key));
        }
    }

    private static void reject(RateLimiter.Decision decision) {
        if (!decision.allowed()) {
            throw new TooManyRequestsException(decision.retryAfterSeconds());
        }
    }

    private static String normalize(String phone) {
        return phone == null ? "" : phone.trim();
    }
}
