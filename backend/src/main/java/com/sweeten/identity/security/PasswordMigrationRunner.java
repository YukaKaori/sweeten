package com.sweeten.identity.security;

import com.sweeten.identity.mapper.AccountMapper;
import com.sweeten.identity.model.StaffAccount;
import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.logging.nologging.NoLoggingImpl;
import org.apache.ibatis.session.SqlSessionFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * 员工密码格式迁移（明文 → BCrypt）—— 只作为一次性命令在 migration profile 下运行。
 * <p>
 * 三种模式（app.password-migration.mode，migration profile 中取自环境变量 PASSWORD_MIGRATION_MODE）：
 * <ul>
 *   <li><b>preview</b>（默认）：只统计并列出需要迁移的账号用户名，<b>不修改任何数据</b>；</li>
 *   <li><b>execute</b>：把明文密码哈希后写回。已是 BCrypt（$2a$ / $2b$ / $2y$）的账号与空密码账号不动，可重复执行；
 *       只有密码仍是读取时的明文才写入（迁移期间员工自己改过密码则跳过）；</li>
 *   <li><b>verify</b>：检查是否还有明文密码，有则以退出码 {@value #EXIT_PLAINTEXT_REMAINING} 结束。</li>
 * </ul>
 * 安全约束：
 * <ul>
 *   <li>日志只出现账号用户名与数量，绝不输出密码或哈希；单个账号写入失败只记录异常类型（不记录异常消息）；</li>
 *   <li>MyBatis 不是 NoLoggingImpl（例如开发配置的 StdOutImpl 会打印 SQL 结果行，连同明文密码）或当前是 Web 应用上下文时，
 *       拒绝执行并以退出码 {@value #EXIT_REFUSED} 结束；</li>
 *   <li>执行完由 {@code SweetenApplication.main} 关闭上下文并以 {@link #getExitCode()} 退出，不会留下常驻进程。</li>
 * </ul>
 * 步骤见 docs/runbooks/PASSWORD_MIGRATION.md；配置见 application-migration.yml。
 */
@Slf4j
@Component
public class PasswordMigrationRunner implements ApplicationRunner, ExitCodeGenerator {

    public static final String ENABLED_PROPERTY = "spring.password.migration.enabled";

    static final int EXIT_OK = 0;
    static final int EXIT_FAILED = 1;
    static final int EXIT_REFUSED = 2;
    static final int EXIT_PLAINTEXT_REMAINING = 3;

    enum Mode { PREVIEW, EXECUTE, VERIFY }

    private final AccountMapper accountMapper;
    private final boolean migrationEnabled;
    private final String modeValue;
    /** 返回 null 表示运行环境安全；否则返回拒绝执行的原因 */
    private final Supplier<String> safetyCheck;
    private volatile int exitCode = EXIT_OK;

    @Autowired
    public PasswordMigrationRunner(AccountMapper accountMapper,
                                   @Value("${" + ENABLED_PROPERTY + ":false}") boolean migrationEnabled,
                                   @Value("${app.password-migration.mode:preview}") String modeValue,
                                   ObjectProvider<SqlSessionFactory> sqlSessionFactory,
                                   ApplicationContext applicationContext) {
        this(accountMapper, migrationEnabled, modeValue,
                () -> unsafeEnvironment(sqlSessionFactory.getIfAvailable(), applicationContext));
    }

    PasswordMigrationRunner(AccountMapper accountMapper, boolean migrationEnabled, String modeValue,
                            Supplier<String> safetyCheck) {
        this.accountMapper = accountMapper;
        this.migrationEnabled = migrationEnabled;
        this.modeValue = modeValue;
        this.safetyCheck = safetyCheck;
    }

    /** 是否以迁移命令方式启动（SweetenApplication.main 据此在完成后退出进程） */
    public static boolean isEnabled(Environment environment) {
        return environment.getProperty(ENABLED_PROPERTY, Boolean.class, false);
    }

    /** BCrypt 的各个版本前缀都视为已加密，避免把哈希当作明文再哈希一次（会导致该账号无法登录） */
    static boolean isBcryptHash(String password) {
        return password != null && (password.startsWith("$2a$") || password.startsWith("$2b$") || password.startsWith("$2y$"));
    }

    private static boolean isPlaintext(String password) {
        return password != null && !password.isEmpty() && !isBcryptHash(password);
    }

    static String unsafeEnvironment(SqlSessionFactory sqlSessionFactory, ApplicationContext context) {
        if (context instanceof WebServerApplicationContext) {
            return "当前是 Web 应用上下文（会对外提供 HTTP 服务）。请只用 migration profile 运行（spring.main.web-application-type=none）";
        }
        if (sqlSessionFactory == null || sqlSessionFactory.getConfiguration().getLogImpl() != NoLoggingImpl.class) {
            return "MyBatis 未关闭 SQL 日志，账号行（含密码）可能被打印。请只用 migration profile 运行（log-impl=NoLoggingImpl）";
        }
        return null;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!migrationEnabled) {
            log.debug("密码迁移未启用，跳过");
            return;
        }
        Mode mode = parseMode(modeValue);
        if (mode == null) {
            log.error("拒绝执行密码迁移：未知的模式「{}」，可选 preview / execute / verify", modeValue);
            exitCode = EXIT_REFUSED;
            return;
        }
        String unsafe = safetyCheck.get();
        if (unsafe != null) {
            log.error("拒绝执行密码迁移：{}", unsafe);
            exitCode = EXIT_REFUSED;
            return;
        }

        List<StaffAccount> accounts;
        try {
            accounts = accountMapper.listAll();
        } catch (RuntimeException e) {
            log.error("读取员工账号失败（{}），请检查数据库连接配置", e.getClass().getSimpleName());
            exitCode = EXIT_FAILED;
            return;
        }
        List<StaffAccount> plaintext = accounts.stream().filter(a -> isPlaintext(a.getPassword())).toList();
        List<StaffAccount> empty = accounts.stream()
                .filter(a -> a.getPassword() == null || a.getPassword().isEmpty()).toList();
        log.info("[{}] 员工账号共 {} 个：已是 BCrypt {} 个，明文 {} 个，空密码 {} 个",
                mode, accounts.size(), accounts.size() - plaintext.size() - empty.size(), plaintext.size(), empty.size());
        empty.forEach(a -> log.warn("账号 {} 没有密码，迁移不会处理，请为其重置密码", a.getUsername()));

        exitCode = switch (mode) {
            case PREVIEW -> preview(plaintext);
            case EXECUTE -> execute(plaintext);
            case VERIFY -> verify(plaintext);
        };
    }

    private int preview(List<StaffAccount> plaintext) {
        plaintext.forEach(a -> log.info("待迁移：{}", a.getUsername()));
        log.info("预览完成，未修改任何数据。确认无误后以 PASSWORD_MIGRATION_MODE=execute 执行");
        return EXIT_OK;
    }

    private int execute(List<StaffAccount> plaintext) {
        int migrated = 0;
        int changedMeanwhile = 0;
        int failed = 0;
        for (StaffAccount account : plaintext) {
            try {
                if (accountMapper.migratePassword(account.getId(), account.getPassword(),
                        BCryptUtils.hashPassword(account.getPassword())) > 0) {
                    migrated++;
                    log.info("已迁移：{}", account.getUsername());
                } else {
                    changedMeanwhile++;
                    log.warn("账号 {} 的密码在迁移期间已被修改，未覆盖", account.getUsername());
                }
            } catch (RuntimeException e) {
                failed++;
                // 不记录异常消息与堆栈：驱动 / MyBatis 的消息里可能带出参数
                log.error("账号 {} 迁移失败（{}）", account.getUsername(), e.getClass().getSimpleName());
            }
        }
        log.info("执行完成：已迁移 {} 个，期间已改密码而跳过 {} 个，失败 {} 个。请再以 PASSWORD_MIGRATION_MODE=verify 校验",
                migrated, changedMeanwhile, failed);
        return failed == 0 ? EXIT_OK : EXIT_FAILED;
    }

    private int verify(List<StaffAccount> plaintext) {
        if (plaintext.isEmpty()) {
            log.info("校验通过：没有明文密码");
            return EXIT_OK;
        }
        plaintext.forEach(a -> log.warn("仍为明文：{}", a.getUsername()));
        log.warn("校验未通过：仍有 {} 个明文密码", plaintext.size());
        return EXIT_PLAINTEXT_REMAINING;
    }

    private static Mode parseMode(String value) {
        if (value == null) {
            return null;
        }
        try {
            return Mode.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @Override
    public int getExitCode() {
        return exitCode;
    }
}
