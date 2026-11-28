-- H2 内存冒烟测试专用补充种子：将测试账号 admin 的密码设为演示口令 123456 的真实 BCrypt(12) 哈希（与 sql/seed/dev_seed_admin.sql 一致）
UPDATE emp SET password = '$2a$12$EomIDadCnBiJUlmkayLOxOwLOapjnNGEwowEoq7aojNH65qzjYskC' WHERE id = 1 AND username = 'admin';
