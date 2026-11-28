# 运维手册：员工密码迁移为 BCrypt

> 适用场景：从很早期的数据库升级（员工密码仍是明文）。现有库与 `sql/init_all.sql` 建出的新库都已是 BCrypt 哈希，**通常不需要**执行——先做第 2 步的预览确认。
>
> 2026-11-01（M1）修订：迁移改为**一次性命令**，分预览 / 执行 / 校验三步；不再启动 HTTP 服务，执行完自动退出；
> 不打印 SQL，日志里只有账号用户名与数量。此前的写法（`--spring.profiles.active=migration` 沿用开发配置）会起完整的
> Web 服务、不会退出，并且开发配置的 SQL 日志会把账号行连同明文密码打到控制台——不要再按旧版本手册操作。

## 原理

`com.sweeten.identity.security.PasswordMigrationRunner` 只在 `migration` profile 下运行（`application-migration.yml`）：

| 项目 | 行为 |
|---|---|
| 模式 | 环境变量 `PASSWORD_MIGRATION_MODE`：`preview`（默认，只统计、列出待迁移的用户名，不改数据）/ `execute`（写入哈希）/ `verify`（检查是否还有明文） |
| 识别规则 | 以 `$2a$` / `$2b$` / `$2y$` 开头的视为已是 BCrypt，一律跳过；空密码只告警、不处理；其余视为明文。与登录校验的规则一致，不改变任何现有密码的可用性 |
| 写入 | 明文用 BCrypt（cost 12）哈希后写回，原密码继续可用；只有密码仍是读取时的值才写入（迁移期间员工在运行中的系统里改过密码则跳过、不覆盖）；可重复执行 |
| 不泄密 | MyBatis 日志为 `NoLoggingImpl`、关闭事务 `DEBUG` 日志，输出只含用户名与数量；读取或单个账号写入失败只记录异常类型名（不打印异常消息与堆栈）。若检测到 SQL 日志未关闭或处于 Web 上下文，**拒绝执行** |
| 不常驻 | `spring.main.web-application-type=none`（同时关闭 Knife4j / SpringDoc、Redis 缓存与 OSS），不监听任何端口；执行完由 `SweetenApplication.main` 关闭上下文并退出 |
| 显式连接 | `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` 必须显式提供（profile 中没有默认值，避免误连本机开发库） |

退出码：`0` 成功 · `1` 有账号写入失败 · `2` 拒绝执行（配置不安全或模式未知，未改任何数据）· `3` 校验发现仍有明文。

## 步骤

**只单独使用 `migration` profile**，不要与 `prod` 或其他 profile 组合（其他 profile 可能重新打开 SQL 日志，届时迁移会拒绝执行）。

1. **备份数据库**并确认能恢复：

   ```bash
   mysqldump -u <dba> -p dessertshop > dessertshop_backup_$(date +%Y%m%d).sql
   ```

2. **预览**（默认模式，不修改任何数据）：

   ```bash
   cd backend
   mvn -q -f pom.xml package -DskipTests
   DB_URL='jdbc:mysql://<host>:3306/dessertshop' DB_USERNAME='<dba>' DB_PASSWORD='<密码>' \
     java -jar target/sweeten-server.jar --spring.profiles.active=migration
   ```

   输出形如 `[PREVIEW] 员工账号共 N 个：已是 BCrypt a 个，明文 b 个，空密码 c 个`，以及 `待迁移：<用户名>` 列表。
   明文为 0 时到此结束，无需迁移。也可以用只读 SQL 交叉核对：
   `SELECT COUNT(*) FROM emp WHERE password NOT LIKE '$2_$%' OR password IS NULL;`

3. **执行**（需店长确认预览结果后进行）：

   ```bash
   PASSWORD_MIGRATION_MODE=execute DB_URL=... DB_USERNAME=... DB_PASSWORD=... \
     java -jar target/sweeten-server.jar --spring.profiles.active=migration
   ```

   退出码 0 且输出 `执行完成：已迁移 N 个……` 即完成；进程会自行退出。

4. **校验**：

   ```bash
   PASSWORD_MIGRATION_MODE=verify DB_URL=... DB_USERNAME=... DB_PASSWORD=... \
     java -jar target/sweeten-server.jar --spring.profiles.active=migration
   ```

   退出码 0（`校验通过：没有明文密码`）后，正常启动应用，请被迁移的员工用原密码登录验证（`POST /login`）。

不要在命令行或日志里记录任何真实密码；上面的 `<密码>` 指数据库账号的密码，建议用环境变量文件或交互输入提供。

## 回滚

迁移只修改 `emp.password`（以及 `update_time`）。如需回滚，用第 1 步的备份恢复该列或整库：

```bash
mysql -u <dba> -p dessertshop < dessertshop_backup_YYYYMMDD.sql
```

## 相关

- 新增员工与修改密码时由应用自动加密（`EmpServiceImpl.save`、`AuthServiceImpl.changePassword`），无需迁移。
- 早期的手工 SQL 方案已归档到 `backend/sql/archive/password_migration.sql`，不要再使用。
- 测试：`PasswordMigrationRunnerTest`（三种模式、退出码、拒绝条件、日志不含密码与哈希，纯内存）与
  `PasswordMigrationCommandTest`（以 migration profile 启动 H2 上的真实上下文：不是 Web 上下文、日志无敏感值、退出码）。
