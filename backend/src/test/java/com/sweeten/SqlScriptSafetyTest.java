package com.sweeten;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 数据库脚本的静态安全检查（不连接任何数据库）：初始化脚本重复执行不会提权，账号类操作只能显式执行。
 * 参考数据幂等执行同时由 RoleAssignmentIntegrationTest 与 CI 冒烟任务在 H2（MySQL 兼容模式）下验证，见 .github/workflows/ci.yml。
 */
@DisplayName("数据库脚本安全")
class SqlScriptSafetyTest {

    private static final Path SQL = Path.of("sql");
    private static final Pattern WRITE_TO_USER_ROLE =
            Pattern.compile("\\b(insert(\\s+ignore)?\\s+into|update|delete\\s+\\w*\\s*from|delete|replace\\s+into)\\s+[^;]*?\\bsys_user_role\\b");

    /** 去掉 -- 行注释与块注释，避免注释里的示例语句干扰判断 */
    private static String statements(Path file) throws IOException {
        String text = Files.readString(file, StandardCharsets.UTF_8);
        text = text.replaceAll("(?s)/\\*.*?\\*/", " ");
        return text.replaceAll("(?m)--.*$", " ").toLowerCase(Locale.ROOT);
    }

    @Test
    @DisplayName("rbac_init.sql 只含参考数据：不写 sys_user_role，重复执行不会给任何员工绑定角色")
    void rbacInitNeverTouchesUserRoleBindings() throws IOException {
        String sql = statements(SQL.resolve("schema/rbac_init.sql"));
        Matcher m = WRITE_TO_USER_ROLE.matcher(sql);
        assertFalse(m.find(), () -> "rbac_init.sql 不应写 sys_user_role，发现：" + m.group());
        assertFalse(sql.contains("from emp"), "rbac_init.sql 不应读取员工表批量授权");
    }

    @Test
    @DisplayName("init_all.sql 只引用 schema/ 与 seed/（不会执行 ops/、archive/、migrations/ 中的脚本）")
    void initAllSourcesOnlySchemaAndSeed() throws IOException {
        List<String> sources = Pattern.compile("(?m)^\\s*source\\s+(\\S+)").matcher(statements(SQL.resolve("init_all.sql")))
                .results().map(r -> r.group(1)).toList();
        assertFalse(sources.isEmpty());
        for (String source : sources) {
            assertTrue(source.startsWith("sql/schema/") || source.startsWith("sql/seed/"), source);
        }
    }

    @Test
    @DisplayName("种子数据里唯一的超级管理员绑定是本地默认管理员 admin")
    void onlyDevSeedBindsSuperAdminForAdmin() throws IOException {
        try (Stream<Path> files = Files.list(SQL.resolve("seed"))) {
            for (Path file : files.toList()) {
                String sql = statements(file);
                if (WRITE_TO_USER_ROLE.matcher(sql).find()) {
                    assertEquals("dev_seed_admin.sql", file.getFileName().toString());
                    assertTrue(sql.contains("where e.username = 'admin'"), "只允许绑定 admin");
                }
            }
        }
    }

    @Test
    @DisplayName("ops/ 中的账号操作默认是占位符：未修改就执行不会改动任何人的角色")
    void opsScriptsDefaultToNoOp() throws IOException {
        assertTrue(Files.readString(SQL.resolve("ops/grant_super_admin.sql")).contains("SET @target_username = 'CHANGE_ME';"));
        String exit = Files.readString(SQL.resolve("ops/rbac_grey_exit.sql"));
        assertTrue(exit.contains("SET @keep_admins = 'CHANGE_ME';"));
        // 收回 super_admin 的删除语句必须以"保留名单至少有一人存在"为条件
        String exitStatements = statements(SQL.resolve("ops/rbac_grey_exit.sql"));
        Matcher delete = Pattern.compile("(?s)delete\\s+ur\\s+from\\s+sys_user_role.*?;").matcher(exitStatements);
        assertTrue(delete.find());
        assertTrue(delete.group().contains("@keep_count > 0"), delete.group());
    }

    @Test
    @DisplayName("archive/ 中的脚本都带\"请勿执行\"警告")
    void archivedScriptsCarryWarnings() throws IOException {
        try (Stream<Path> files = Files.list(SQL.resolve("archive"))) {
            for (Path file : files.toList()) {
                assertTrue(Files.readString(file, StandardCharsets.UTF_8).contains("请勿执行"), file.toString());
            }
        }
    }
}
