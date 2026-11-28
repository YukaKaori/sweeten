package com.sweeten.identity.security;

import com.sweeten.SweetenApplication;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 以 migration profile 启动真实的应用上下文（H2，受 TestDatabaseGuard 约束）：
 * 不是 Web 上下文（不监听端口）、按模式执行、日志不含任何密码或哈希、退出码与 SweetenApplication.main 使用的一致。
 * <p>
 * 进程级的"执行完自动退出"由 SweetenApplication.main 调用 SpringApplication.exit 完成；这里断言该调用会关闭上下文并
 * 返回迁移结果。打包后的 jar 在一次性 MySQL 上的实际退出行为由 CI 端到端任务验证。
 */
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("密码迁移命令（migration profile）")
class PasswordMigrationCommandTest {

    private static final String PLAIN = "Legacy-Plain-4821";

    private static ConfigurableApplicationContext start(String database, String mode, boolean seed) {
        // 命令行参数优先级高于 application-test.yml，用独立的库名；测试 profile 排在后面以覆盖 migration 的数据源占位符
        return new SpringApplicationBuilder(SweetenApplication.class)
                .profiles("migration", "test")
                .run("--spring.datasource.url=jdbc:h2:mem:" + database
                                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1;NON_KEYWORDS=BEGIN,END",
                        "--app.password-migration.mode=" + mode,
                        "--spring.sql.init.mode=" + (seed ? "always" : "never"),
                        "--spring.sql.init.data-locations=classpath:data.sql,classpath:password-migration-test-data.sql");
    }

    private static String passwordOf(ConfigurableApplicationContext context, String username) {
        return context.getBean(JdbcTemplate.class).queryForObject("select password from emp where username = ?", String.class, username);
    }

    private static void assertNoSecrets(CapturedOutput output) {
        assertFalse(output.getAll().contains(PLAIN), "日志中出现了明文密码");
        assertFalse(output.getAll().contains("$2a$"), "日志中出现了 BCrypt 哈希");
        assertFalse(output.getAll().contains("update emp set password"), "日志中出现了 SQL");
    }

    @Test
    @DisplayName("preview：不启动 Web 服务、不修改数据，列出待迁移账号，退出码 0，上下文随之关闭")
    void previewChangesNothingAndExits(CapturedOutput output) {
        ConfigurableApplicationContext context = start("migration_preview", "preview", true);
        assertFalse(context instanceof WebServerApplicationContext, "迁移命令不应创建 Web 服务");
        assertEquals(PLAIN, passwordOf(context, "legacy01"));
        assertEquals(0, SpringApplication.exit(context));
        assertFalse(context.isActive(), "退出后上下文应已关闭");
        assertTrue(output.getAll().contains("待迁移：legacy01"));
        assertNoSecrets(output);
    }

    @Test
    @DisplayName("execute → verify：只迁移明文账号，原密码仍可用，已是哈希的账号不变；校验通过")
    void executeThenVerify(CapturedOutput output) {
        ConfigurableApplicationContext execute = start("migration_execute", "execute", true);
        String adminHashBefore = "$2a$10$N.zmdr9k7uOCQb376NoUnuTJ8iAt6Z5EHsM8lE9lBOsl7iAt6Z5Eh";
        String migrated = passwordOf(execute, "legacy01");
        assertTrue(PasswordMigrationRunner.isBcryptHash(migrated));
        assertTrue(BCryptUtils.verifyPassword(PLAIN, migrated));
        assertEquals(adminHashBefore, passwordOf(execute, "admin"));
        assertEquals(0, SpringApplication.exit(execute));

        ConfigurableApplicationContext verify = start("migration_execute", "verify", false);
        assertEquals(0, SpringApplication.exit(verify));
        assertTrue(output.getAll().contains("已迁移：legacy01"));
        assertTrue(output.getAll().contains("校验通过"));
        assertNoSecrets(output);
    }

    @Test
    @DisplayName("verify：仍有明文密码时退出码 3")
    void verifyFailsWhilePlaintextRemains(CapturedOutput output) {
        ConfigurableApplicationContext verify = start("migration_verify", "verify", true);
        assertEquals(PasswordMigrationRunner.EXIT_PLAINTEXT_REMAINING, SpringApplication.exit(verify));
        assertNoSecrets(output);
    }

    @Test
    @DisplayName("若外部参数强行打开 MyBatis SQL 日志，拒绝执行且不读库、不泄露任何密码（退出码 2）")
    void refusesWhenSqlLoggingReEnabled(CapturedOutput output) {
        ConfigurableApplicationContext refused = new SpringApplicationBuilder(SweetenApplication.class)
                .profiles("migration", "test")
                .run("--spring.datasource.url=jdbc:h2:mem:migration_refused;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1;NON_KEYWORDS=BEGIN,END",
                        "--app.password-migration.mode=execute",
                        "--mybatis.configuration.log-impl=org.apache.ibatis.logging.stdout.StdOutImpl",
                        "--spring.sql.init.data-locations=classpath:data.sql,classpath:password-migration-test-data.sql");
        assertEquals(PLAIN, passwordOf(refused, "legacy01"), "安全检查未通过时不得修改账号密码");
        assertEquals(PasswordMigrationRunner.EXIT_REFUSED, SpringApplication.exit(refused));
        assertNoSecrets(output);
    }
}
