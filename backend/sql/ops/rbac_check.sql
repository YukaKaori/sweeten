-- =====================================================================
-- 运维检查（只读）：员工角色现状。授予 / 收回超级管理员、灰度退出前后各执行一次。
--   mysql -u <dba> -p dessertshop < sql/ops/rbac_check.sql
-- =====================================================================

-- 1) 每位员工的职位与角色
SELECT e.id, e.username, e.name, e.job,
       COALESCE((SELECT GROUP_CONCAT(r.code ORDER BY r.code) FROM sys_user_role ur
                 JOIN sys_role r ON r.id = ur.role_id WHERE ur.user_id = e.id), '(无角色)') AS roles
FROM emp e
ORDER BY e.id;

-- 2) 超级管理员人数（应 ≥ 1；灰度期间等于员工总数）
SELECT COUNT(*) AS super_admin_count, (SELECT COUNT(*) FROM emp) AS employee_count
FROM sys_user_role ur JOIN sys_role r ON r.id = ur.role_id AND r.code = 'super_admin';

-- 3) 指向不存在员工或角色的绑定（删除员工的旧版本可能遗留，应为空）
SELECT ur.* FROM sys_user_role ur
LEFT JOIN emp e ON e.id = ur.user_id
LEFT JOIN sys_role r ON r.id = ur.role_id
WHERE e.id IS NULL OR r.id IS NULL;
