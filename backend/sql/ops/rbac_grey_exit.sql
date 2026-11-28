-- =====================================================================
-- 运维操作：退出 RBAC 灰度期（全员 super_admin → 按职位的最小权限）—— 一次性，执行前必须备份并征得店长同意
--
-- 背景：2026-07 上线 RBAC 时给全部员工额外绑定了 super_admin（灰度），因此目前人人都等同店长。
-- 原文档里的退出写法按 "job IS NULL OR job <> 1" 删除 super_admin，会把没有填职位的唯一管理员一起降级、
-- 导致无人能管理员工与权限。本脚本改为：
--   1) 由执行人**明确列出**要保留超级管理员的登录名（@keep_admins，逗号分隔）；
--   2) 列出的人确保拥有 super_admin；其余员工补齐按职位的默认角色（与应用的 DefaultRolePolicy 一致：
--      1 经理→manager、2 副经理→manager、3 实习生→warehouse、4 线上运营→cashier、5 财务出纳→finance）；
--   3) 只有当列出的登录名里**至少有一个真实存在**时，才收回其他人的 super_admin；否则不做任何删除；
--   4) 删除前把 sys_user_role 整表备份到 sys_user_role_bak_grey_exit（已存在则保留首次备份）。
--
-- 用法：
--   mysqldump -u <dba> -p dessertshop sys_user_role > sys_user_role_before_exit.sql   # 额外的文件备份
--   修改 @keep_admins 后执行：mysql -u <dba> -p dessertshop < sql/ops/rbac_grey_exit.sql
-- 执行后：员工最多 30 秒内按新角色生效；请让大家重新登录，并用 sql/ops/rbac_check.sql 复核。
-- 回滚：见文末（从备份表恢复）。
-- =====================================================================

SET @keep_admins = 'CHANGE_ME';   -- ← 必填：保留超级管理员的登录名，逗号分隔，如 'admin,owner01'

DROP TEMPORARY TABLE IF EXISTS tmp_keep_admins;
CREATE TEMPORARY TABLE tmp_keep_admins (user_id INT PRIMARY KEY);
INSERT INTO tmp_keep_admins (user_id)
SELECT id FROM emp WHERE FIND_IN_SET(username, REPLACE(@keep_admins, ' ', '')) > 0;
SET @keep_count = (SELECT COUNT(*) FROM tmp_keep_admins);

-- 预览：将保留超级管理员的员工（为空则下面不会收回任何人的 super_admin）
SELECT e.id, e.username, e.name, e.job FROM emp e WHERE e.id IN (SELECT user_id FROM tmp_keep_admins);

CREATE TABLE IF NOT EXISTS sys_user_role_bak_grey_exit AS SELECT * FROM sys_user_role;

START TRANSACTION;

-- 1) 保留名单确保拥有 super_admin
INSERT IGNORE INTO sys_user_role (user_id, role_id)
SELECT t.user_id, r.id FROM tmp_keep_admins t JOIN sys_role r ON r.code = 'super_admin'
WHERE @keep_count > 0;

-- 2) 其他员工补齐按职位的默认角色（不含 super_admin；职位为空或未知的员工不分配角色，需另行授权）
INSERT IGNORE INTO sys_user_role (user_id, role_id)
SELECT e.id, r.id
FROM emp e
JOIN sys_role r ON r.code = CASE e.job
    WHEN 1 THEN 'manager'
    WHEN 2 THEN 'manager'
    WHEN 3 THEN 'warehouse'
    WHEN 4 THEN 'cashier'
    WHEN 5 THEN 'finance'
END
WHERE @keep_count > 0
  AND e.id NOT IN (SELECT user_id FROM tmp_keep_admins);

-- 3) 收回名单之外所有人的 super_admin（名单为空 / 无一存在时不删除任何记录）
DELETE ur FROM sys_user_role ur
JOIN sys_role r ON r.id = ur.role_id AND r.code = 'super_admin'
WHERE @keep_count > 0
  AND ur.user_id NOT IN (SELECT user_id FROM tmp_keep_admins);

COMMIT;

-- 复核：超级管理员名单，以及没有任何角色的员工（登录后没有业务权限）
SELECT 'super_admin' AS kind, e.id, e.username, e.name, e.job FROM sys_user_role ur
JOIN sys_role r ON r.id = ur.role_id AND r.code = 'super_admin' JOIN emp e ON e.id = ur.user_id
UNION ALL
SELECT 'no_role', e.id, e.username, e.name, e.job FROM emp e
WHERE NOT EXISTS (SELECT 1 FROM sys_user_role ur WHERE ur.user_id = e.id)
ORDER BY kind, id;

DROP TEMPORARY TABLE IF EXISTS tmp_keep_admins;

-- ---------------------------------------------------------------------
-- 回滚（恢复到退出前的绑定；只在确认需要回退时执行）：
-- START TRANSACTION;
-- DELETE FROM sys_user_role;
-- INSERT INTO sys_user_role SELECT * FROM sys_user_role_bak_grey_exit;
-- COMMIT;
-- 确认无需回滚后可删除备份表：DROP TABLE sys_user_role_bak_grey_exit;
-- ---------------------------------------------------------------------
