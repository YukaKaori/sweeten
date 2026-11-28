package com.sweeten.identity;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sweeten.identity.security.JwtUtils;
import com.sweeten.support.BaseTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 员工角色分配与超级管理员保护（M1）：走真实 TokenFilter + PermissionAspect + EmpServiceImpl + H2。
 * <p>
 * 种子：1=admin（super_admin）、2=chef01（cashier）、3=nobody（无角色）；本类另建 10=manager01（manager）
 * 并给 manager 角色补齐员工管理权限（测试种子只含权限码子集）。
 */
@AutoConfigureMockMvc
@TestPropertySource(properties =
        "spring.datasource.url=jdbc:h2:mem:roleassigntest;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1;NON_KEYWORDS=BEGIN,END")
@DisplayName("员工角色分配与超级管理员保护")
class RoleAssignmentIntegrationTest extends BaseTest {

    private static final String BCRYPT_123456 = "$2a$10$N.zmdr9k7uOCQb376NoUnuTJ8iAt6Z5EHsM8lE9lBOsl7iAt6Z5Eh";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JwtUtils jwtUtils;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void seedManager() {
        for (String code : List.of("emp:emp:create", "emp:emp:update")) {
            if (jdbc.queryForObject("select count(*) from sys_permission where code = ?", Integer.class, code) == 0) {
                jdbc.update("insert into sys_permission (code, name, module) values (?, ?, 'emp')", code, code);
            }
        }
        for (String code : List.of("emp:emp:list", "emp:emp:create", "emp:emp:update", "emp:emp:delete")) {
            Integer permissionId = jdbc.queryForObject("select id from sys_permission where code = ?", Integer.class, code);
            if (jdbc.queryForObject("select count(*) from sys_role_permission where role_id = 2 and permission_id = ?",
                    Integer.class, permissionId) == 0) {
                jdbc.update("insert into sys_role_permission (role_id, permission_id) values (2, ?)", permissionId);
            }
        }
        if (jdbc.queryForObject("select count(*) from emp where id = 10", Integer.class) == 0) {
            jdbc.update("insert into emp (id, username, password, name, gender, job) values (10, 'manager01', ?, '副店长', 1, 2)",
                    BCRYPT_123456);
            jdbc.update("insert into sys_user_role (user_id, role_id) values (10, 2)");
            // 显式插入 id=10 后将自增序列推进到 100，避免后续 createEmployee 自增 ID 与测试显式种子主键冲突
            jdbc.execute("alter table emp alter column id restart with 100");
        }
    }

    private String token(int id, String username) {
        return jwtUtils.generateJwt(Map.of("id", id, "username", username, "roles", List.of("ignored")));
    }

    private String admin() {
        return token(1, "admin");
    }

    private String manager() {
        return token(10, "manager01");
    }

    private List<String> rolesOf(String username) {
        return jdbc.queryForList("select r.code from sys_user_role ur join sys_role r on r.id = ur.role_id "
                + "join emp e on e.id = ur.user_id where e.username = ? order by r.code", String.class, username);
    }

    private List<Integer> superAdmins() {
        return jdbc.queryForList("select ur.user_id from sys_user_role ur join sys_role r on r.id = ur.role_id "
                + "where r.code = 'super_admin' order by ur.user_id", Integer.class);
    }

    private void createEmployee(String token, String username, Integer job) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of(
                "username", username, "password", "Init-Pass-1", "name", "新同事", "gender", 1));
        if (job != null) {
            body.put("job", job);
        }
        mockMvc.perform(post("/emps").header("token", token)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(1));
    }

    @Test
    @DisplayName("新员工按职位得到最小权限角色：经理→manager、线上运营→cashier；未填 / 未知职位没有任何角色")
    void newEmployeesGetJobMappedLeastPrivilegeRoles() throws Exception {
        createEmployee(admin(), "newmgr01", 1);
        createEmployee(admin(), "newops01", 4);
        createEmployee(admin(), "nojob001", null);
        createEmployee(admin(), "oddjob01", 99);

        assertEquals(List.of("manager"), rolesOf("newmgr01"));
        assertEquals(List.of("cashier"), rolesOf("newops01"));
        assertEquals(List.of(), rolesOf("nojob001"));
        assertEquals(List.of(), rolesOf("oddjob01"));
        assertEquals(List.of(1), superAdmins(), "新增员工不得产生新的超级管理员");
    }

    @Test
    @DisplayName("副店长新增「经理」职位的员工也只得到 manager，无法借此制造超级管理员")
    void managerCannotCreateSuperAdmin() throws Exception {
        createEmployee(manager(), "mgrmade1", 1);
        assertEquals(List.of("manager"), rolesOf("mgrmade1"));
        assertEquals(List.of(1), superAdmins());
    }

    @Test
    @DisplayName("没有角色的员工能登录但没有任何业务权限（不会默认获得管理权限）")
    void unmappedEmployeeHasNoPrivileges() throws Exception {
        createEmployee(admin(), "nojob002", null);
        Integer id = jdbc.queryForObject("select id from emp where username = 'nojob002'", Integer.class);
        mockMvc.perform(get("/emps").param("page", "1").param("pageSize", "10").header("token", token(id, "nojob002")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("副店长不能删除或修改超级管理员的账号（403），超级管理员保持不变")
    void managerCannotDeleteOrModifySuperAdmin() throws Exception {
        mockMvc.perform(delete("/emps").param("ids", "1").header("token", manager()))
                .andExpect(status().isForbidden());
        String update = objectMapper.writeValueAsString(Map.of("id", 1, "username", "hijacked", "name", "改名", "gender", 1));
        mockMvc.perform(put("/emps").header("token", manager()).contentType(MediaType.APPLICATION_JSON).content(update))
                .andExpect(status().isForbidden());

        assertEquals("admin", jdbc.queryForObject("select username from emp where id = 1", String.class));
        assertEquals(List.of(1), superAdmins());
        // 现有管理员的访问不受影响
        mockMvc.perform(get("/emps").param("page", "1").param("pageSize", "10").header("token", admin()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("副店长仍可正常管理普通员工（合法工作流不受影响）")
    void managerCanStillManageRegularEmployees() throws Exception {
        createEmployee(manager(), "regular1", 4);
        Integer id = jdbc.queryForObject("select id from emp where username = 'regular1'", Integer.class);
        String update = objectMapper.writeValueAsString(Map.of("id", id, "username", "regular1", "name", "改过名", "gender", 2));
        mockMvc.perform(put("/emps").header("token", manager()).contentType(MediaType.APPLICATION_JSON).content(update))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/emps").param("ids", String.valueOf(id)).header("token", manager()))
                .andExpect(status().isOk());
        assertEquals(0, jdbc.queryForObject("select count(*) from sys_user_role where user_id = ?", Integer.class, id));
    }

    @Test
    @DisplayName("不能删除最后一位超级管理员（含历史孤立角色行存在时）；还有其他有效超级管理员时可以删除")
    void lastSuperAdminIsProtected() throws Exception {
        // 模拟旧版本遗留的孤立角色绑定（员工已不存在，仅剩 sys_user_role 行）：不能因此误判还有第二位管理员
        jdbc.update("insert into sys_user_role (user_id, role_id) values (9999, 1)");
        try {
            mockMvc.perform(delete("/emps").param("ids", "1").header("token", admin()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.msg", containsString("最后一位超级管理员")));
            assertEquals(1, jdbc.queryForObject("select count(*) from emp where id = 1", Integer.class));
        } finally {
            jdbc.update("delete from sys_user_role where user_id = 9999");
        }

        jdbc.update("insert into emp (id, username, password, name, gender) values (11, 'owner002', ?, '第二店长', 1)", BCRYPT_123456);
        jdbc.update("insert into sys_user_role (user_id, role_id) values (11, 1)");
        mockMvc.perform(delete("/emps").param("ids", "1,11").header("token", admin()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(delete("/emps").param("ids", "11").header("token", admin()))
                .andExpect(status().isOk());
        assertEquals(List.of(1), superAdmins());
    }

    @Test
    @DisplayName("超级管理员编辑自身档案后仍保留 super_admin；重复执行 rbac_init.sql 不会给任何员工提权")
    void preservingAdminOnUpdateAndRepeatedRbacInit() throws Exception {
        String selfUpdate = objectMapper.writeValueAsString(
                Map.of("id", 1, "username", "admin", "name", "店长本人", "gender", 1, "job", 1));
        mockMvc.perform(put("/emps").header("token", admin()).contentType(MediaType.APPLICATION_JSON).content(selfUpdate))
                .andExpect(status().isOk());
        assertEquals(List.of("super_admin"), rolesOf("admin"));

        try (Connection conn = dataSource.getConnection()) {
            FileSystemResource script = new FileSystemResource(Path.of("sql/schema/rbac_init.sql"));
            ScriptUtils.executeSqlScript(conn, script);
            ScriptUtils.executeSqlScript(conn, script);
        }
        assertEquals(List.of("super_admin"), rolesOf("admin"), "重复初始化不应影响现有超级管理员");
        assertEquals(List.of("cashier"), rolesOf("chef01"), "重复初始化不应把普通员工提权为超级管理员");
        assertEquals(List.of(), rolesOf("nobody"), "重复初始化不应给无角色员工绑定角色");
        assertEquals(List.of(1), superAdmins());
    }
}
