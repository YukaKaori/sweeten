-- =====================================================================
-- 运维操作：授予（或收回）超级管理员 super_admin —— 由具备数据库权限的负责人有意识地执行
--
-- 适用：新库创建第一个管理员（在 DEPLOYMENT.md「创建第一个管理员」之后）、店长交接、补授权。
-- 应用里没有任何接口能授予 super_admin：新员工只会按职位得到最小权限角色（见 identity 模块 DefaultRolePolicy），
-- 提升为超级管理员只能走本脚本。执行人与原因请记入交接 / 变更记录。
--
-- 用法：把下面的用户名改成目标员工的登录名后整体执行（mysql 客户端或 DataGrip 均可）：
--   mysql -u <dba> -p dessertshop < sql/ops/grant_super_admin.sql
-- 安全性：
--   - 只对一个明确的用户名生效；用户名不存在时不做任何修改（下方核对结果为空即说明没找到）；
--   - 可重复执行（INSERT IGNORE），不会影响其他员工；
--   - 应用按数据库读取角色，最多 30 秒后生效，无需重启；目标员工重新登录后前端菜单随之更新。
-- =====================================================================

SET @target_username = 'CHANGE_ME';   -- ← 改为目标员工的登录名（emp.username）

-- 1) 执行前核对：目标员工与其当前角色
SELECT e.id, e.username, e.name, e.job,
       (SELECT GROUP_CONCAT(r.code ORDER BY r.code) FROM sys_user_role ur JOIN sys_role r ON r.id = ur.role_id
         WHERE ur.user_id = e.id) AS roles_before
FROM emp e WHERE e.username = @target_username;

-- 2) 授予（用户名不存在时插入 0 行）
INSERT IGNORE INTO sys_user_role (user_id, role_id)
SELECT e.id, r.id FROM emp e JOIN sys_role r ON r.code = 'super_admin'
WHERE e.username = @target_username;

-- 3) 执行后核对：当前全部超级管理员
SELECT e.id, e.username, e.name FROM sys_user_role ur
JOIN sys_role r ON r.id = ur.role_id AND r.code = 'super_admin'
JOIN emp e ON e.id = ur.user_id
ORDER BY e.id;

-- ---------------------------------------------------------------------
-- 收回某人的超级管理员（同样只影响一个用户名；**收回前先确认至少还有另一位超级管理员**，
-- 否则将无人能管理员工与权限。应用侧也禁止删除最后一位超级管理员的账号）：
-- SET @target_username = 'CHANGE_ME';
-- DELETE ur FROM sys_user_role ur
--   JOIN sys_role r ON r.id = ur.role_id AND r.code = 'super_admin'
--   JOIN emp e ON e.id = ur.user_id
--  WHERE e.username = @target_username
--    AND (SELECT cnt FROM (SELECT COUNT(*) AS cnt FROM sys_user_role x
--                            JOIN sys_role y ON y.id = x.role_id AND y.code = 'super_admin'
--                            JOIN emp z ON z.id = x.user_id) t) > 1;
-- ---------------------------------------------------------------------
