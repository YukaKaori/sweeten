package com.sweeten.storefront.web;

import com.sweeten.customer.model.Member;
import com.sweeten.customer.model.PointsLog;
import com.sweeten.promotion.model.MemberCoupon;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 顾客商城会员接口的对外数据裁剪。
 * <p>
 * 这些接口在 M2 接入顾客身份认证之前只凭手机号（+ 会员 ID）识别，调用方不一定是会员本人，
 * 因此只返回会员中心页面实际展示所需的字段：
 * <ul>
 *   <li>会员：ID（积分兑换要回传）、<b>脱敏</b>姓名、调用方自己提供的手机号、等级、积分、成长值、累计订单数；
 *       不再返回生日、累计消费金额、累计积分、注册 / 更新时间；</li>
 *   <li>优惠券：展示字段与有效期，不返回会员 ID、模板 ID、领取 / 使用记录与关联订单；</li>
 *   <li>积分流水：类型、分值、时间与说明；说明里的完整订单号只保留尾号（完整订单号 + 手机号即可查单）。</li>
 * </ul>
 */
final class StorefrontMemberViews {

    /** 订单号：DS + 时间戳 + 随机数（历史订单号同样以 DS + 数字构成） */
    private static final Pattern ORDER_NO = Pattern.compile("DS\\d{4,}");

    private StorefrontMemberViews() {
    }

    /** GET /mobile/member/profile 的响应（结构与字段名保持不变，只去掉未展示的敏感字段） */
    @SuppressWarnings("unchecked")
    static Map<String, Object> profile(Map<String, Object> source) {
        Map<String, Object> out = new LinkedHashMap<>();
        boolean exists = Boolean.TRUE.equals(source.get("exists"));
        out.put("exists", exists);
        if (!exists) {
            return out;
        }
        out.put("member", member((Member) source.get("member")));
        out.put("coupons", coupons((List<MemberCoupon>) source.get("coupons")));
        out.put("recentPointsLog", pointsLog((List<PointsLog>) source.get("recentPointsLog")));
        out.put("levelName", source.get("levelName"));
        out.put("nextLevelGrowth", source.get("nextLevelGrowth"));
        out.put("growthProgress", source.get("growthProgress"));
        return out;
    }

    static Map<String, Object> member(Member m) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", m.getId());
        out.put("name", maskName(m.getName()));
        out.put("phone", m.getPhone()); // 与调用方传入的手机号相同，不额外泄露
        out.put("level", m.getLevel());
        out.put("points", m.getPoints());
        out.put("growth", m.getGrowth());
        out.put("orderCount", m.getOrderCount());
        return out;
    }

    static List<Map<String, Object>> coupons(List<MemberCoupon> coupons) {
        return coupons == null ? List.of() : coupons.stream().map(StorefrontMemberViews::coupon).toList();
    }

    static Map<String, Object> coupon(MemberCoupon c) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", c.getId());
        out.put("couponName", c.getCouponName());
        out.put("couponType", c.getCouponType());
        out.put("threshold", c.getThreshold());
        out.put("discount", c.getDiscount());
        out.put("reduceAmount", c.getReduceAmount());
        out.put("expireAt", c.getExpireAt());
        return out;
    }

    static List<Map<String, Object>> pointsLog(List<PointsLog> logs) {
        return logs == null ? List.of() : logs.stream().map(StorefrontMemberViews::pointsLogEntry).toList();
    }

    static Map<String, Object> pointsLogEntry(PointsLog log) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", log.getId());
        out.put("type", log.getType());
        out.put("points", log.getPoints());
        out.put("reason", maskOrderNumbers(log.getReason()));
        out.put("createdAt", log.getCreatedAt());
        return out;
    }

    /** 姓名只保留首字：林晚晴 → 林**；单字 → * */
    static String maskName(String name) {
        if (name == null || name.isBlank()) {
            return "";
        }
        String trimmed = name.trim();
        int first = trimmed.offsetByCodePoints(0, 1);
        int rest = trimmed.codePointCount(first, trimmed.length());
        return rest == 0 ? "*" : trimmed.substring(0, first) + "*".repeat(rest);
    }

    /** 说明里的订单号只保留尾号 4 位：DS20261101093015123456 → DS****3456（短单号全部遮蔽） */
    static String maskOrderNumbers(String text) {
        if (text == null) {
            return null;
        }
        return ORDER_NO.matcher(text).replaceAll(m -> {
            String no = m.group();
            return no.length() <= 6 ? "DS****" : "DS****" + no.substring(no.length() - 4);
        });
    }
}
