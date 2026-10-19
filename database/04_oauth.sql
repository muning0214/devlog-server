-- =============================================================================
-- DevLog · 增量迁移：接入第三方登录（GitHub / 以后可加微信）
-- =============================================================================
-- 面向「已经建过库」的环境。全新安装不需要跑这个文件——
-- 01_schema.sql 里已经包含了同样两处改动。
--
-- 本文件可重复执行：ALTER 改列属性与 CREATE TABLE IF NOT EXISTS 都是幂等的。
--
-- 执行：mysql -u root -p < 04_oauth.sql
-- =============================================================================

USE `blog_db`;

-- -----------------------------------------------------------------------------
-- 1. users.password 放开为可空
--
-- 第三方登录创建的账号没有密码——它不是一个「密码为空串」的账号，
-- 而是「这个账号根本没有密码」这个登录方式。用 NULL 表达才准确，
-- 也能让登录逻辑明确地拒绝「拿密码登录一个没有密码的账号」。
-- -----------------------------------------------------------------------------
ALTER TABLE `users`
  MODIFY COLUMN `password` VARCHAR(100) DEFAULT NULL
  COMMENT 'BCrypt 哈希；纯第三方登录的账号没有密码，为 NULL';

-- -----------------------------------------------------------------------------
-- 2. user_identities · 第三方登录身份
-- 详见 01_schema.sql 里的说明：独立成表是为了以后加 provider 不用改结构；
-- 用物理删除是因为「同一第三方身份全局唯一」会被逻辑删除撞坏。
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `user_identities` (
  `id`                BIGINT       NOT NULL AUTO_INCREMENT,
  `user_id`           BIGINT       NOT NULL                COMMENT 'users.id',
  `provider`          VARCHAR(32)  NOT NULL                COMMENT 'github / wechat …',
  `provider_user_id`  VARCHAR(128) NOT NULL                COMMENT '第三方侧的唯一标识；统一按字符串存，兼容数字 id 与 openid',
  `provider_username` VARCHAR(128) NOT NULL DEFAULT ''     COMMENT '第三方侧登录名，仅用于展示',
  `provider_avatar`   VARCHAR(500) DEFAULT NULL            COMMENT '第三方侧头像地址',
  `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_identity_provider` (`provider`, `provider_user_id`),
  KEY `idx_identity_user` (`user_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '第三方登录身份';
