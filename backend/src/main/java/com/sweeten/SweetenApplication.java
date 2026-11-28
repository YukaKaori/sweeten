package com.sweeten;

import com.sweeten.identity.security.PasswordMigrationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;

@SpringBootApplication
public class SweetenApplication {

    public static void main(String[] args) {
        ConfigurableApplicationContext context = SpringApplication.run(SweetenApplication.class, args);
        // 密码迁移（migration profile）是一次性命令：执行完关闭上下文，以迁移结果作为进程退出码
        if (PasswordMigrationRunner.isEnabled(context.getEnvironment())) {
            System.exit(SpringApplication.exit(context));
        }
    }
}
