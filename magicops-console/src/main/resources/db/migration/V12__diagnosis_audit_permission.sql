-- MagicOps 诊断审计查看权限
-- 切片 42：诊断命令执行写审计。诊断审计只对安全审计员和平台管理员开放，
-- 其余角色即使持有 audit:read，在通用审计接口里也查不到诊断事件。

INSERT INTO permissions (code, display_name, description, resource_type, category) VALUES
    ('diagnosis:audit:read', '诊断审计查看', '查看诊断命令执行与拒绝的审计记录', 'global', 'diagnosis');

-- AUDITOR、PLATFORM_ADMIN
INSERT INTO role_permissions (role_id, permission_id, granted_at)
SELECT r.id, p.id, CURRENT_TIMESTAMP
FROM roles r, permissions p
WHERE r.name IN ('AUDITOR', 'PLATFORM_ADMIN')
AND p.code = 'diagnosis:audit:read';
