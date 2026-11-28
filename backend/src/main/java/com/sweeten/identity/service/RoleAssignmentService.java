package com.sweeten.identity.service;

import java.util.List;
import java.util.Optional;

/**
 * 员工角色绑定（RBAC 写操作在应用内的唯一入口）。
 * <p>
 * staff 模块新增 / 删除员工时调用。应用内<b>不提供</b>授予 super_admin 的途径：
 * 新员工只按职位得到最小权限角色（{@link DefaultRolePolicy}），超级管理员由负责人执行
 * sql/ops/grant_super_admin.sql 授予。
 */
public interface RoleAssignmentService {

    /**
     * 为新员工按职位绑定默认角色（绝不包含 super_admin）。
     *
     * @return 实际绑定的角色码；职位未填 / 未知时不绑定任何角色，返回 empty
     */
    Optional<String> assignDefaultRole(Integer userId, Integer job);

    /** 当前全部超级管理员的员工 ID（以数据库为准） */
    List<Integer> superAdminIds();

    /** 删除员工时解除全部角色绑定，并让这些账号已签发的令牌立即失效 */
    void revokeAll(List<Integer> userIds);
}
