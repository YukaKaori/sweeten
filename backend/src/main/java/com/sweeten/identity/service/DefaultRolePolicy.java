package com.sweeten.identity.service;

import com.sweeten.identity.security.PermissionAspect;

import java.util.Map;
import java.util.Optional;

/**
 * 新员工的默认角色（最小权限）：按职位 emp.job 映射，<b>任何职位都不会自动获得 super_admin</b>。
 * <p>
 * 职位码与前端 JOB_LIST、sql/ops/rbac_grey_exit.sql 一致：
 * <pre>
 *   1 经理     → manager    （店长 / 超级管理员须经 sql/ops/grant_super_admin.sql 有意识地授予）
 *   2 副经理   → manager
 *   3 实习生   → warehouse  （仓管 / 后厨：库存、甜品只读）
 *   4 线上运营 → cashier    （收银 / 运营：订单、客户、会员、甜品只读）
 *   5 财务出纳 → finance    （报表、订单只读）
 *   未填 / 未知 → 不分配角色（能登录，但没有任何业务权限，需管理员另行授权）
 * </pre>
 * 2026-07 的初始迁移曾把「经理」映射为 super_admin，并在灰度期给所有人绑定 super_admin；
 * 由于 manager 角色拥有 emp:emp:create，沿用那套映射时"新增一个经理"就能制造出超级管理员。
 */
public final class DefaultRolePolicy {

    /** 职位 → 默认角色码 */
    static final Map<Integer, String> JOB_TO_ROLE = Map.of(
            1, "manager",
            2, "manager",
            3, "warehouse",
            4, "cashier",
            5, "finance");

    static {
        if (JOB_TO_ROLE.containsValue(PermissionAspect.SUPER_ADMIN)) {
            throw new ExceptionInInitializerError("默认角色映射不得包含 super_admin");
        }
    }

    private DefaultRolePolicy() {
    }

    /** 职位对应的默认角色；未填或未知职位返回 empty（不分配任何角色） */
    public static Optional<String> roleFor(Integer job) {
        return job == null ? Optional.empty() : Optional.ofNullable(JOB_TO_ROLE.get(job));
    }
}
