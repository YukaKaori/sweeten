package com.sweeten.support;

import com.sweeten.media.storage.AliyunOSSOperator;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.cache.CacheManager;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.jdbc.datasource.AbstractDriverBasedDataSource;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;

import javax.sql.DataSource;

/**
 * 测试安全闸：测试上下文不得连接真实的数据库或对象存储。
 * <ul>
 *   <li><b>数据源</b>：任何 {@link DataSource} bean 都必须指向 H2 内存库（或 Spring 的嵌入式测试库）。
 *       Hikari、DriverManagerDataSource / SimpleDriverDataSource 以及包装它们的代理都会被检查；
 *       无法确认地址的数据源类型一律拒绝（fail closed）；</li>
 *   <li><b>对象存储</b>：创建 OSS 上传组件时 aliyun.oss.endpoint 必须为空。开发机的环境变量里有真实的 OSS 凭证，
 *       endpoint 一旦指向真实 bucket，上传类测试就会写入线上 bucket。</li>
 * </ul>
 * 经 src/test/resources/META-INF/spring.factories 注册，只存在于测试 classpath，对 Maven 与 IDE 中运行的每个
 * Spring 测试上下文（含 SpringApplicationBuilder 启动的上下文）都生效。忘记加 {@code @ActiveProfiles("test")}
 * （或不继承 {@link BaseTest}）的测试会在创建这些 bean 时立即失败，早于任何连接
 * ——曾经就有测试直连真实库并改写员工密码。
 * <p>
 * 不覆盖的情况：测试代码自己用 JDBC {@code DriverManager} 直接连库。代码评审时禁止这样写。
 */
public class TestDatabaseGuard implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    static final String ALLOWED_URL_PREFIX = "jdbc:h2:mem:";
    /** 嵌入式测试库（@AutoConfigureTestDatabase 替换出的 EmbeddedDatabase）在进程内创建，视为安全 */
    static final String EMBEDDED = ALLOWED_URL_PREFIX + "embedded";

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        Environment environment = context.getEnvironment();
        context.getBeanFactory().addBeanPostProcessor(new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                // Hikari 连接池在首次 getConnection 时才建立连接，此处校验早于任何连接
                if (bean instanceof DataSource dataSource) {
                    check(jdbcUrlOf(dataSource));
                }
                if (bean instanceof AliyunOSSOperator) {
                    checkObjectStorage(environment.getProperty("aliyun.oss.endpoint"));
                }
                if (bean instanceof CacheManager cacheManager) {
                    checkCacheManager(cacheManager, environment.getProperty("app.cache.enabled"));
                }
                return bean;
            }
        });
    }

    /** 取数据源的 JDBC 地址；无法确定时返回 null（随后被拒绝） */
    static String jdbcUrlOf(DataSource dataSource) {
        if (dataSource instanceof HikariDataSource hikari) {
            return hikari.getJdbcUrl();
        }
        if (dataSource instanceof AbstractDriverBasedDataSource driverBased) {
            return driverBased.getUrl();
        }
        if (dataSource instanceof EmbeddedDatabase) {
            return EMBEDDED;
        }
        if (dataSource instanceof DelegatingDataSource delegating && delegating.getTargetDataSource() != null) {
            return jdbcUrlOf(delegating.getTargetDataSource());
        }
        return null;
    }

    static void check(String jdbcUrl) {
        if (jdbcUrl == null || !jdbcUrl.startsWith(ALLOWED_URL_PREFIX)) {
            throw new IllegalStateException("测试只允许使用 H2 内存库，当前数据源为 " + jdbcUrl
                    + "。请给测试类加 @ActiveProfiles(\"test\")（集成测试继承 BaseTest），不要连接真实数据库。");
        }
    }

    static void checkObjectStorage(String endpoint) {
        if (endpoint != null && !endpoint.isBlank()) {
            throw new IllegalStateException("测试不允许连接对象存储（aliyun.oss.endpoint=" + endpoint
                    + "）：开发机环境变量中有真实的 OSS 凭证。请在 test profile 下运行，该 profile 已清空 endpoint。");
        }
    }

    static void checkCacheManager(CacheManager cacheManager, String cacheEnabled) {
        if (cacheManager instanceof RedisCacheManager
                || (cacheManager != null && cacheManager.getClass().getName().startsWith("com.sweeten.common.cache.RedisConfig$")
                && Boolean.parseBoolean(cacheEnabled == null ? "true" : cacheEnabled))) {
            throw new IllegalStateException("测试不允许连接真实 Redis 缓存（当前 CacheManager="
                    + cacheManager.getClass().getName() + "）。请在 test profile 下运行（app.cache.enabled=false）。");
        }
    }
}
