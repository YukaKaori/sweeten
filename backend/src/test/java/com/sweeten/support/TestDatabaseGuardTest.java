package com.sweeten.support;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy;

import javax.sql.DataSource;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

@DisplayName("测试安全闸")
class TestDatabaseGuardTest {

    private static final String REAL_MYSQL = "jdbc:mysql://localhost:3306/dessertshop";

    private static void guard(DataSource dataSource) {
        TestDatabaseGuard.check(TestDatabaseGuard.jdbcUrlOf(dataSource));
    }

    @Test
    @DisplayName("拒绝开发机真实 MySQL（application.yml 的默认数据源）与任何非 H2 内存库")
    void rejectsRealDatabases() {
        assertThrows(IllegalStateException.class, () -> TestDatabaseGuard.check(REAL_MYSQL));
        assertThrows(IllegalStateException.class, () -> TestDatabaseGuard.check("jdbc:h2:file:./data/db"));
        assertThrows(IllegalStateException.class, () -> TestDatabaseGuard.check(null));
    }

    @Test
    @DisplayName("允许 H2 内存库")
    void allowsInMemoryH2() {
        assertDoesNotThrow(() -> TestDatabaseGuard.check("jdbc:h2:mem:testdb;MODE=MySQL"));
    }

    @Test
    @DisplayName("Hikari 之外的数据源类型与代理同样受检；无法确认地址的类型一律拒绝")
    void inspectsAllDataSourceTypes() {
        try (HikariDataSource hikari = new HikariDataSource()) {
            hikari.setJdbcUrl(REAL_MYSQL);
            assertThrows(IllegalStateException.class, () -> guard(hikari));
        }
        assertThrows(IllegalStateException.class, () -> guard(new DriverManagerDataSource(REAL_MYSQL)));
        assertThrows(IllegalStateException.class,
                () -> guard(new TransactionAwareDataSourceProxy(new DriverManagerDataSource(REAL_MYSQL))));
        assertThrows(IllegalStateException.class, () -> guard(mock(DataSource.class)));

        SimpleDriverDataSource h2 = new SimpleDriverDataSource();
        h2.setUrl("jdbc:h2:mem:guardtest");
        assertDoesNotThrow(() -> guard(h2));
        assertDoesNotThrow(() -> guard(new TransactionAwareDataSourceProxy(h2)));
    }

    @Test
    @DisplayName("对象存储：测试上下文中 OSS endpoint 必须为空")
    void rejectsRealObjectStorage() {
        assertDoesNotThrow(() -> TestDatabaseGuard.checkObjectStorage(null));
        assertDoesNotThrow(() -> TestDatabaseGuard.checkObjectStorage(""));
        assertThrows(IllegalStateException.class,
                () -> TestDatabaseGuard.checkObjectStorage("https://oss-cn-beijing.aliyuncs.com"));
    }

    @Test
    @DisplayName("缓存：测试上下文不得启用 RedisCacheManager，允许 NoOpCacheManager")
    void rejectsRealRedisCacheManager() {
        assertDoesNotThrow(() -> TestDatabaseGuard.checkCacheManager(
                new org.springframework.cache.support.NoOpCacheManager(), "false"));
        assertThrows(IllegalStateException.class, () -> TestDatabaseGuard.checkCacheManager(
                mock(org.springframework.data.redis.cache.RedisCacheManager.class), "true"));
    }
}
