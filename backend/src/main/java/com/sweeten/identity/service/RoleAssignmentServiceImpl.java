package com.sweeten.identity.service;

import com.sweeten.identity.mapper.SysRoleMapper;
import com.sweeten.identity.security.PermissionAspect;
import com.sweeten.identity.security.UserRoleLoader;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class RoleAssignmentServiceImpl implements RoleAssignmentService {

    private final SysRoleMapper sysRoleMapper;
    private final UserRoleLoader userRoleLoader;

    @Override
    public Optional<String> assignDefaultRole(Integer userId, Integer job) {
        Optional<String> role = DefaultRolePolicy.roleFor(job);
        if (role.isEmpty()) {
            log.warn("新员工 {} 的职位 {} 没有对应的默认角色，未分配任何角色（登录后无业务权限，需由管理员授权）", userId, job);
            return Optional.empty();
        }
        Integer roleId = sysRoleMapper.selectRoleIdByCode(role.get());
        if (roleId == null) {
            log.error("角色 {} 不存在（是否未执行 sql/schema/rbac_init.sql？），新员工 {} 未分配角色", role.get(), userId);
            return Optional.empty();
        }
        sysRoleMapper.insertUserRole(userId, roleId);
        userRoleLoader.evict(List.of(userId));
        log.info("新员工 {} 按职位 {} 分配默认角色 {}", userId, job, role.get());
        return role;
    }

    @Override
    public List<Integer> superAdminIds() {
        return sysRoleMapper.selectUserIdsByRoleCode(PermissionAspect.SUPER_ADMIN);
    }

    @Override
    public void revokeAll(List<Integer> userIds) {
        sysRoleMapper.deleteUserRolesByUserIds(userIds);
        // 已登录的被删员工立即失去访问权（TokenFilter 按库校验账号）
        userRoleLoader.evict(userIds);
    }
}
