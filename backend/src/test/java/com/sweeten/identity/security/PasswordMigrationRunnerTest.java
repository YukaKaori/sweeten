package com.sweeten.identity.security;

import com.sweeten.identity.mapper.AccountMapper;
import com.sweeten.identity.model.StaffAccount;
import org.apache.ibatis.logging.nologging.NoLoggingImpl;
import org.apache.ibatis.logging.stdout.StdOutImpl;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.web.servlet.context.AnnotationConfigServletWebServerApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * 密码格式迁移（纯单元测试，替代原先直连真实数据库执行迁移的 PasswordMigrationTest）：
 * 三种模式、退出码、拒绝执行的条件，以及日志中不出现任何密码或哈希。
 */
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("密码格式迁移")
class PasswordMigrationRunnerTest {

    private static final String PLAIN = "Plain-Secret-7731";
    private static final String HASH_2A = "$2a$12$EomIDadCnBiJUlmkayLOxOwLOapjnNGEwowEoq7aojNH65qzjYskC";

    private static StaffAccount account(int id, String username, String password) {
        StaffAccount a = new StaffAccount();
        a.setId(id);
        a.setUsername(username);
        a.setPassword(password);
        return a;
    }

    private static AccountMapper mapperWithMixedAccounts() {
        AccountMapper mapper = mock(AccountMapper.class);
        when(mapper.listAll()).thenReturn(List.of(
                account(1, "plain", PLAIN),
                account(2, "hashed2a", HASH_2A),
                account(3, "hashed2b", "$2b$12$EomIDadCnBiJUlmkayLOxOwLOapjnNGEwowEoq7aojNH65qzjYskC"),
                account(4, "hashed2y", "$2y$12$EomIDadCnBiJUlmkayLOxOwLOapjnNGEwowEoq7aojNH65qzjYskC"),
                account(5, "empty", null)));
        return mapper;
    }

    private static PasswordMigrationRunner runner(AccountMapper mapper, boolean enabled, String mode) {
        return new PasswordMigrationRunner(mapper, enabled, mode, () -> null);
    }

    private static void run(PasswordMigrationRunner runner) {
        runner.run(new DefaultApplicationArguments());
    }

    private static void assertNoSecrets(CapturedOutput output) {
        assertFalse(output.getAll().contains(PLAIN), "日志中出现了明文密码");
        assertFalse(output.getAll().contains("$2a$"), "日志中出现了 BCrypt 哈希");
        assertFalse(output.getAll().contains("$2b$"), "日志中出现了 BCrypt 哈希");
    }

    @Test
    @DisplayName("未启用：不读取也不修改任何账号")
    void disabledByDefault() {
        AccountMapper mapper = mock(AccountMapper.class);
        PasswordMigrationRunner runner = runner(mapper, false, "execute");
        run(runner);
        verifyNoInteractions(mapper);
        assertEquals(PasswordMigrationRunner.EXIT_OK, runner.getExitCode());
    }

    @Test
    @DisplayName("preview（默认模式）：只统计并列出用户名，不写任何数据，日志不含密码与哈希")
    void previewChangesNothing(CapturedOutput output) {
        AccountMapper mapper = mapperWithMixedAccounts();
        PasswordMigrationRunner runner = runner(mapper, true, "preview");
        run(runner);
        verify(mapper, never()).migratePassword(anyInt(), anyString(), anyString());
        verify(mapper, never()).updatePassword(anyInt(), anyString());
        assertEquals(PasswordMigrationRunner.EXIT_OK, runner.getExitCode());
        assertTrue(output.getAll().contains("待迁移：plain"));
        assertNoSecrets(output);
    }

    @Test
    @DisplayName("execute：只迁移明文；任何版本的 BCrypt 哈希与空密码都不改动；写入以原明文为条件")
    void executeMigratesOnlyPlaintext(CapturedOutput output) {
        AccountMapper mapper = mapperWithMixedAccounts();
        when(mapper.migratePassword(eq(1), eq(PLAIN), anyString())).thenReturn(1);
        PasswordMigrationRunner runner = runner(mapper, true, "execute");
        run(runner);

        ArgumentCaptor<String> hash = ArgumentCaptor.forClass(String.class);
        verify(mapper, times(1)).migratePassword(eq(1), eq(PLAIN), hash.capture());
        verify(mapper, times(1)).migratePassword(anyInt(), anyString(), anyString());
        verify(mapper, never()).updatePassword(anyInt(), anyString());
        assertTrue(BCryptUtils.verifyPassword(PLAIN, hash.getValue()), "迁移后原密码应仍可用");
        assertEquals(PasswordMigrationRunner.EXIT_OK, runner.getExitCode());
        assertNoSecrets(output);
    }

    @Test
    @DisplayName("execute：迁移期间密码已被本人修改（条件更新 0 行）→ 不覆盖、不算失败")
    void executeDoesNotOverwriteConcurrentPasswordChange() {
        AccountMapper mapper = mapperWithMixedAccounts();
        when(mapper.migratePassword(anyInt(), anyString(), anyString())).thenReturn(0);
        PasswordMigrationRunner runner = runner(mapper, true, "execute");
        run(runner);
        assertEquals(PasswordMigrationRunner.EXIT_OK, runner.getExitCode());
    }

    @Test
    @DisplayName("execute：单个账号写入失败 → 退出码 1，日志只记录异常类型（不含消息里可能带出的参数）")
    void executeReportsFailureWithoutLeakingMessage(CapturedOutput output) {
        AccountMapper mapper = mapperWithMixedAccounts();
        when(mapper.migratePassword(anyInt(), anyString(), anyString()))
                .thenThrow(new DataIntegrityViolationException("Data too long, value=" + PLAIN));
        PasswordMigrationRunner runner = runner(mapper, true, "execute");
        run(runner);
        assertEquals(PasswordMigrationRunner.EXIT_FAILED, runner.getExitCode());
        assertTrue(output.getAll().contains("DataIntegrityViolationException"));
        assertNoSecrets(output);
    }

    @Test
    @DisplayName("verify：仍有明文 → 退出码 3；全部为哈希 → 0；均不写数据")
    void verifyReportsRemainingPlaintext(CapturedOutput output) {
        AccountMapper withPlain = mapperWithMixedAccounts();
        PasswordMigrationRunner failing = runner(withPlain, true, "verify");
        run(failing);
        assertEquals(PasswordMigrationRunner.EXIT_PLAINTEXT_REMAINING, failing.getExitCode());
        verify(withPlain, never()).migratePassword(anyInt(), anyString(), anyString());

        AccountMapper allHashed = mock(AccountMapper.class);
        when(allHashed.listAll()).thenReturn(List.of(account(2, "hashed2a", HASH_2A)));
        PasswordMigrationRunner passing = runner(allHashed, true, "verify");
        run(passing);
        assertEquals(PasswordMigrationRunner.EXIT_OK, passing.getExitCode());
        assertNoSecrets(output);
    }

    @Test
    @DisplayName("未知模式 → 拒绝执行（退出码 2），不读取账号")
    void unknownModeIsRefused() {
        AccountMapper mapper = mock(AccountMapper.class);
        PasswordMigrationRunner runner = runner(mapper, true, "force");
        run(runner);
        assertEquals(PasswordMigrationRunner.EXIT_REFUSED, runner.getExitCode());
        verifyNoInteractions(mapper);
    }

    @Test
    @DisplayName("运行环境不安全（安全检查返回原因）→ 拒绝执行（退出码 2），不读取账号")
    void unsafeEnvironmentIsRefused() {
        AccountMapper mapper = mock(AccountMapper.class);
        PasswordMigrationRunner runner = new PasswordMigrationRunner(mapper, true, "execute", () -> "SQL 日志未关闭");
        run(runner);
        assertEquals(PasswordMigrationRunner.EXIT_REFUSED, runner.getExitCode());
        verifyNoInteractions(mapper);
    }

    @Test
    @DisplayName("安全检查：MyBatis 会打印 SQL（StdOutImpl）或处于 Web 上下文时给出拒绝原因；NoLoggingImpl + 非 Web 上下文通过")
    void safetyCheckDetectsSqlLoggingAndWebContext() {
        SqlSessionFactory noLogging = sqlSessionFactory(NoLoggingImpl.class);
        SqlSessionFactory stdout = sqlSessionFactory(StdOutImpl.class);
        try (GenericApplicationContext plain = new GenericApplicationContext();
             AnnotationConfigServletWebServerApplicationContext web = new AnnotationConfigServletWebServerApplicationContext()) {
            assertNull(PasswordMigrationRunner.unsafeEnvironment(noLogging, plain));
            assertNotNull(PasswordMigrationRunner.unsafeEnvironment(stdout, plain));
            assertNotNull(PasswordMigrationRunner.unsafeEnvironment(null, plain));
            assertNotNull(PasswordMigrationRunner.unsafeEnvironment(noLogging, web));
        }
    }

    private static SqlSessionFactory sqlSessionFactory(Class<? extends org.apache.ibatis.logging.Log> logImpl) {
        // 用 mock 而不是 setLogImpl：后者会顺带修改 MyBatis 全局的 LogFactory
        Configuration configuration = mock(Configuration.class);
        doReturn(logImpl).when(configuration).getLogImpl();
        SqlSessionFactory factory = mock(SqlSessionFactory.class);
        when(factory.getConfiguration()).thenReturn(configuration);
        return factory;
    }
}
