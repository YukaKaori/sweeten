-- =====================================================================
-- ⚠ 已归档的历史脚本（2026-11-01 归档）：仅保留作历史记录，请勿执行。
-- 原为 schema/rbac_init.sql 的第 8、9 步，是 2026-07 给存量库上线 RBAC 时的一次性迁移，存量库早已执行过。
-- 问题：每次执行都会把职位为「经理」的员工绑定为 super_admin，并给**全部员工**补绑 super_admin（灰度），
--       灰度退出后再执行就会让所有人重新成为超级管理员。
-- 现行做法：rbac_init.sql 只含参考数据；新员工的默认角色由应用按职位分配（不含 super_admin）；
--          授予超级管理员与灰度退出见 sql/ops/。说明见 sql/README.md。
-- =====================================================================

-- ---------- 8. 用户-角色初始迁移 (emp.job → 角色) ----------
-- job: 1=经理 2=副经理 3=实习生 4=线上运营 5=财务出纳 (与前端 JOB_LIST 一致)
INSERT IGNORE INTO sys_user_role (user_id, role_id)
SELECT e.id, r.id
FROM emp e
JOIN sys_role r ON r.code = CASE e.job
    WHEN 1 THEN 'super_admin'
    WHEN 2 THEN 'manager'
    WHEN 3 THEN 'warehouse'
    WHEN 4 THEN 'cashier'
    WHEN 5 THEN 'finance'
END;

-- ---------- 9. 灰度: 全员额外绑定 super_admin (上线后行为与现状一致) ----------
INSERT IGNORE INTO sys_user_role (user_id, role_id)
SELECT e.id, (SELECT id FROM sys_role WHERE code = 'super_admin')
FROM emp e;

-- 原文末的灰度退出写法（会把没有填职位的唯一管理员一起降级），已由 sql/ops/rbac_grey_exit.sql 取代：
-- DELETE ur FROM sys_user_role ur
--   JOIN sys_role r ON ur.role_id = r.id AND r.code = 'super_admin'
--   JOIN emp e ON ur.user_id = e.id
--  WHERE e.job IS NULL OR e.job <> 1;
