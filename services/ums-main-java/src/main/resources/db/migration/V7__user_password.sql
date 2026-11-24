-- ============================================================
-- V7：LOCAL 登录增加密码校验
-- cp_user 增加 password_hash（BCrypt），NULL = 未设置密码（登录被拒）
-- admin 种子账号默认密码 Admin@123（首次登录后请在用户管理中重置）
-- ============================================================

ALTER TABLE `cp_user`
  ADD COLUMN `password_hash` VARCHAR(100) NULL
  COMMENT 'LOCAL 模式密码哈希（BCrypt）；NULL=未设置密码，禁止密码登录' AFTER `external_id`;

-- admin 默认密码：Admin@123（BCrypt cost=12）
UPDATE `cp_user`
SET `password_hash` = '$2a$12$6JlEULLzrIwGvTvFKkB9suF94uNGpAcw.HODlO3LmbQ6IxljiDoz2'
WHERE `username` = 'admin' AND `provider` = 'LOCAL';
