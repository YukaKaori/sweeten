package com.sweeten.storefront.web;

import com.sweeten.common.exception.NotFoundException;
import com.sweeten.common.web.Result;
import com.sweeten.customer.service.MemberService;
import com.sweeten.promotion.service.CouponService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 顾客商城会员中心接口（/mobile/** 在 TokenFilter 白名单内，无需员工令牌）。
 * <p>
 * 已知限制：会员目前只凭手机号识别（无短信验证），上线公众服务前需要接入顾客身份认证（M2）。在此之前：
 * 按 IP 与手机号限流（{@link StorefrontGuard}），响应只含会员中心页面展示所需的字段（{@link StorefrontMemberViews}），
 * 日志中的手机号脱敏。
 */
@Slf4j
@RequestMapping("/mobile/member")
@RestController
@Validated
@RequiredArgsConstructor
@Tag(name = "16-顾客商城会员接口", description = "会员资料、积分流水、可用券与积分兑换；路径前缀 /mobile 为历史兼容保留")
public class StorefrontMemberController {

    static final String PHONE_REGEX = "^1[3-9]\\d{9}$";
    static final String PHONE_MESSAGE = "手机号格式不正确";

    private final MemberService memberService;
    private final CouponService couponService;
    private final StorefrontGuard guard;

    /**
     * 会员中心资料（等级、积分、可用券、最近积分记录）
     * GET /mobile/member/profile?phone=13800138001
     */
    @GetMapping("/profile")
    public Result getProfile(@RequestParam @Pattern(regexp = PHONE_REGEX, message = PHONE_MESSAGE) String phone,
                             HttpServletRequest request) {
        guard.acquireByIp(request, StorefrontGuard.PROFILE_PER_IP, StorefrontGuard.PROFILE_PER_IP_HOURLY);
        guard.acquireByPhone(phone, StorefrontGuard.PROFILE_PER_PHONE);
        log.info("商城查询会员信息: phone={}", maskPhone(phone));
        return Result.success(StorefrontMemberViews.profile(memberService.getMemberProfile(phone)));
    }

    /**
     * 积分兑换优惠券
     * POST /mobile/member/redeem
     */
    @PostMapping("/redeem")
    public Result redeem(@RequestBody Map<String, Object> body, HttpServletRequest request) {
        guard.acquireByIp(request, StorefrontGuard.REDEEM_PER_IP);
        Integer memberId = body.get("memberId") instanceof Number n ? n.intValue() : null;
        Integer templateId = body.get("templateId") instanceof Number n ? n.intValue() : null;
        String phone = body.get("phone") instanceof String s ? s.trim() : null;
        if (memberId == null || templateId == null || phone == null || phone.isEmpty()) {
            return Result.error("参数不完整");
        }
        if (!phone.matches(PHONE_REGEX)) {
            return Result.error(PHONE_MESSAGE);
        }
        guard.acquireByPhone(phone, StorefrontGuard.REDEEM_PER_PHONE);
        log.info("积分兑换: memberId={}, phone={}, templateId={}", memberId, maskPhone(phone), templateId);
        Map<String, Object> result = memberService.redeemCoupon(memberId, phone, templateId);
        if (Boolean.TRUE.equals(result.get("success"))) {
            return Result.success(result);
        }
        return Result.error((String) result.get("message"));
    }

    /**
     * 获取会员可用优惠券列表
     * GET /mobile/member/coupons?memberId=1&phone=...
     */
    @GetMapping("/coupons")
    public Result getCoupons(@RequestParam Integer memberId,
                             @RequestParam @Pattern(regexp = PHONE_REGEX, message = PHONE_MESSAGE) String phone,
                             HttpServletRequest request) {
        guard.acquireByIp(request, StorefrontGuard.MEMBER_DETAIL_PER_IP);
        guard.acquireByPhone(phone, StorefrontGuard.MEMBER_DETAIL_PER_PHONE);
        log.info("查询会员优惠券: memberId={}", memberId);
        if (!memberService.memberMatchesPhone(memberId, phone)) {
            throw new NotFoundException("会员不存在");
        }
        return Result.success(StorefrontMemberViews.coupons(memberService.getUsableCoupons(memberId)));
    }

    /**
     * 获取积分日志
     * GET /mobile/member/points-log?memberId=1&phone=...
     */
    @GetMapping("/points-log")
    public Result getPointsLog(@RequestParam Integer memberId,
                               @RequestParam @Pattern(regexp = PHONE_REGEX, message = PHONE_MESSAGE) String phone,
                               HttpServletRequest request) {
        guard.acquireByIp(request, StorefrontGuard.MEMBER_DETAIL_PER_IP);
        guard.acquireByPhone(phone, StorefrontGuard.MEMBER_DETAIL_PER_PHONE);
        log.info("查询积分日志: memberId={}", memberId);
        if (!memberService.memberMatchesPhone(memberId, phone)) {
            throw new NotFoundException("会员不存在");
        }
        return Result.success(StorefrontMemberViews.pointsLog(memberService.getPointsLog(memberId)));
    }

    /**
     * 获取可兑换的优惠券列表（公开的券模板，不含会员信息，不限流）
     * GET /mobile/member/exchange-list
     */
    @GetMapping("/exchange-list")
    public Result getExchangeList() {
        log.info("查询积分兑换券列表");
        return Result.success(couponService.listActive());
    }

    /** 日志脱敏：13800138001 → 138****8001 */
    static String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return "***";
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }
}
