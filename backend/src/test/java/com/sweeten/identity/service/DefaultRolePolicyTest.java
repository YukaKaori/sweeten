package com.sweeten.identity.service;

import com.sweeten.identity.security.PermissionAspect;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("新员工默认角色策略")
class DefaultRolePolicyTest {

    @Test
    @DisplayName("按职位映射最小权限角色（与前端 JOB_LIST、灰度退出脚本一致）")
    void mapsJobsToLeastPrivilegeRoles() {
        assertEquals(Optional.of("manager"), DefaultRolePolicy.roleFor(1));   // 经理：店长权限须另行授予
        assertEquals(Optional.of("manager"), DefaultRolePolicy.roleFor(2));   // 副经理
        assertEquals(Optional.of("warehouse"), DefaultRolePolicy.roleFor(3)); // 实习生
        assertEquals(Optional.of("cashier"), DefaultRolePolicy.roleFor(4));   // 线上运营
        assertEquals(Optional.of("finance"), DefaultRolePolicy.roleFor(5));   // 财务出纳
    }

    @Test
    @DisplayName("未填或未知职位不分配任何角色")
    void unknownJobsGetNoRole() {
        assertTrue(DefaultRolePolicy.roleFor(null).isEmpty());
        for (int job : new int[]{-1, 0, 6, 99, Integer.MAX_VALUE}) {
            assertTrue(DefaultRolePolicy.roleFor(job).isEmpty(), "job=" + job);
        }
    }

    @Test
    @DisplayName("任何职位都不会自动获得 super_admin")
    void neverGrantsSuperAdmin() {
        for (int job = -10; job <= 1000; job++) {
            assertNotEquals(Optional.of(PermissionAspect.SUPER_ADMIN), DefaultRolePolicy.roleFor(job), "job=" + job);
        }
        assertFalse(DefaultRolePolicy.JOB_TO_ROLE.containsValue(PermissionAspect.SUPER_ADMIN));
    }
}
