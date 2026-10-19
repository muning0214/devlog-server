-- =============================================================================
-- DevLog · 数据库结构（MySQL 8.0+）
-- =============================================================================
-- 这是三模块结构中的「数据库」部分，独立于后端与前端。
-- 后端只通过 SQL 脚本了解表结构，SQL 不再散落在 blog-backend/src/main/resources 里。
--
-- 新安装执行顺序：01_schema.sql → 02_seed.sql → 05_core_blog.sql → 06_core_seed.sql（可选）
-- 已有当前项目库使用 05_core_blog.sql 增量迁移，不执行 03_reset.sql。
--
-- 命名约定（重要）：
--   列名刻意与 HTTP 接口返回的 JSON 字段保持一致（例如 views / cover_path /
--   reading_minutes / created_at），后端开启 Jackson 的 SNAKE_CASE 命名策略后
--   Java 的 camelCase 字段会自动序列化成同名 JSON，于是
--   「表列名 = 实体字段 = 接口字段」三者一一对应，不需要任何转换层。
-- =============================================================================

CREATE DATABASE IF NOT EXISTS `blog_db`
  DEFAULT CHARACTER SET utf8mb4
  DEFAULT COLLATE utf8mb4_unicode_ci;

USE `blog_db`;

-- -----------------------------------------------------------------------------
-- users · 作者账号
-- 密码用 BCrypt 存储；公开注册为 READER，作者与管理员由站点运营者配置。
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `users` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT,
  `email`       VARCHAR(120) NOT NULL                COMMENT '登录邮箱，唯一',
  `password`    VARCHAR(100) DEFAULT NULL            COMMENT 'BCrypt 哈希；纯第三方登录的账号没有密码，为 NULL',
  `nickname`    VARCHAR(60)  NOT NULL DEFAULT ''     COMMENT '显示名',
  `avatar_path` VARCHAR(255) DEFAULT NULL            COMMENT '头像对象路径',
  `bio`         VARCHAR(300) DEFAULT NULL            COMMENT '个人简介',
  `role`        VARCHAR(16)  NOT NULL DEFAULT 'READER' COMMENT 'READER / AUTHOR / ADMIN',
  `status`      TINYINT      NOT NULL DEFAULT 1      COMMENT '0-禁用 1-启用',
  `deleted`     TINYINT      NOT NULL DEFAULT 0      COMMENT '逻辑删除',
  `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_email` (`email`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '作者账号';

-- -----------------------------------------------------------------------------
-- user_identities · 第三方登录身份
--
-- 为什么不把 github_id 直接加到 users 上：一个账号可能先后绑定多种登录方式
-- （邮箱密码 / GitHub / 以后可能的企业微信），塞进 users 会变成一串「某平台的 id」列，
-- 加一种登录方式就要改表。独立成表后，接新 provider 只是多一行数据，不动结构。
--
-- 用物理删除（没有 deleted 列）：这张表存的是「身份 → 账号」的映射，
-- 而「同一个第三方身份全局唯一」是它的核心约束。若用逻辑删除，
-- 解绑再绑定会留下多行 deleted=1 的同一身份，直接撞唯一键。
-- article_tags 也是同样的理由用物理删除。
--
-- 刻意不存 access_token：这里只需要「证明你是谁」，不需要代替用户调用第三方接口。
-- 存了就等于把一把长期有效的钥匙放在库里，泄露面变大而收益为零。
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

-- -----------------------------------------------------------------------------
-- articles · 文章
-- 正文是 Markdown 原文，渲染交给前端；cover_path 存的是对象路径而不是完整 URL
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `articles` (
  `id`              BIGINT       NOT NULL AUTO_INCREMENT,
  `user_id`         BIGINT       NOT NULL                COMMENT '作者 users.id',
  `title`           VARCHAR(200) NOT NULL,
  `slug`            VARCHAR(160) NOT NULL                COMMENT 'URL 标识，全局唯一',
  `summary`         VARCHAR(500) DEFAULT NULL            COMMENT '列表页摘要',
  `content`         LONGTEXT     NOT NULL                COMMENT 'Markdown 原文',
  `cover_path`      VARCHAR(500) DEFAULT NULL            COMMENT '封面对象路径',
  `category_id`     BIGINT DEFAULT NULL,
  `allow_comments`  TINYINT NOT NULL DEFAULT 1,
  `status`          VARCHAR(16)  NOT NULL DEFAULT 'draft' COMMENT 'draft / published',
  `featured`        TINYINT      NOT NULL DEFAULT 0      COMMENT '1-首页置顶',
  `views`           INT          NOT NULL DEFAULT 0      COMMENT '阅读量，读详情时原子自增',
  `reading_minutes` INT          NOT NULL DEFAULT 1      COMMENT '预估阅读时长（写入时算好）',
  `published_at`    DATETIME     DEFAULT NULL            COMMENT '首次发布时间',
  `deleted`         TINYINT      NOT NULL DEFAULT 0      COMMENT '逻辑删除',
  `created_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_article_slug` (`slug`),
  KEY `idx_article_feed` (`deleted`, `status`, `featured`, `published_at`),
  KEY `idx_article_author` (`user_id`, `deleted`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '文章';

-- -----------------------------------------------------------------------------
-- tags · 标签
-- 取代原云端设计里的 TEXT[] 数组列，改成真正的关系表，可以附带颜色与描述
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `tags` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT,
  `user_id`     BIGINT       NOT NULL DEFAULT 0      COMMENT '创建者；0 表示系统预置',
  `name`        VARCHAR(60)  NOT NULL                COMMENT '展示名',
  `slug`        VARCHAR(60)  NOT NULL                COMMENT '关联标识，唯一',
  `description` VARCHAR(300) DEFAULT NULL,
  `color`       VARCHAR(16)  NOT NULL DEFAULT '#6366f1',
  `deleted`     TINYINT      NOT NULL DEFAULT 0,
  `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tag_slug` (`slug`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '标签';

-- -----------------------------------------------------------------------------
-- article_tags · 文章与标签的多对多关系
-- 用物理删除（这张表没有 deleted 列）：重复关联会被 uk 拦住，
-- 所以更新标签时必须先删干净再插，逻辑删除在这里反而会撞唯一键
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `article_tags` (
  `id`         BIGINT   NOT NULL AUTO_INCREMENT,
  `article_id` BIGINT   NOT NULL,
  `tag_id`     BIGINT   NOT NULL,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_article_tag` (`article_id`, `tag_id`),
  KEY `idx_at_tag` (`tag_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '文章-标签关联';

-- -----------------------------------------------------------------------------
-- article_attachments · 文章附件
-- 取代原云端设计里的 JSONB 列；附件随文章级联删除
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `article_attachments` (
  `id`         BIGINT       NOT NULL AUTO_INCREMENT,
  `article_id` BIGINT       NOT NULL,
  `name`       VARCHAR(255) NOT NULL              COMMENT '原始文件名（仅用于展示）',
  `path`       VARCHAR(500) NOT NULL              COMMENT '对象路径（磁盘上的随机名）',
  `size_bytes` BIGINT       NOT NULL DEFAULT 0,
  `mime`       VARCHAR(120) NOT NULL DEFAULT '',
  `sort`       INT          NOT NULL DEFAULT 0,
  `created_at` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_att_article` (`article_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '文章附件';

-- -----------------------------------------------------------------------------
-- site_settings · 站点配置（单行表）
-- 站名、副标题、关于页正文等，公开可读，只有作者能改
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `site_settings` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT,
  `user_id`     BIGINT       NOT NULL DEFAULT 0,
  `site_name`   VARCHAR(60)  NOT NULL DEFAULT 'DevLog',
  `tagline`     VARCHAR(120) NOT NULL DEFAULT '',
  `author_name` VARCHAR(60)  NOT NULL DEFAULT '',
  `author_bio`  VARCHAR(300) NOT NULL DEFAULT '',
  `about_md`    MEDIUMTEXT   DEFAULT NULL            COMMENT '关于页 Markdown',
  `avatar_path` VARCHAR(255) DEFAULT NULL,
  `email`       VARCHAR(120) NOT NULL DEFAULT '',
  `github`      VARCHAR(255) NOT NULL DEFAULT '',
  `hero_title` VARCHAR(120) NOT NULL DEFAULT '',
  `hero_subtitle` VARCHAR(300) NOT NULL DEFAULT '',
  `hero_image` VARCHAR(500) NOT NULL DEFAULT '',
  `announcement` VARCHAR(500) NOT NULL DEFAULT '',
  `footer_text` VARCHAR(300) NOT NULL DEFAULT '',
  `icp` VARCHAR(80) NOT NULL DEFAULT '',
  `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '站点配置';


CREATE TABLE IF NOT EXISTS categories (
  id BIGINT NOT NULL AUTO_INCREMENT,
  name VARCHAR(60) NOT NULL,
  slug VARCHAR(80) NOT NULL,
  description VARCHAR(300) NOT NULL DEFAULT '',
  sort INT NOT NULL DEFAULT 0,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id), UNIQUE KEY uk_category_slug (slug)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='文章分类';

CREATE TABLE IF NOT EXISTS comments (
  id BIGINT NOT NULL AUTO_INCREMENT,
  article_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  parent_id BIGINT DEFAULT NULL,
  content VARCHAR(2000) NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'pending',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_comment_article (article_id,status,created_at,id),
  KEY idx_comment_moderation (status,created_at,id),
  KEY idx_comment_rate (user_id,created_at),
  CONSTRAINT fk_comment_article FOREIGN KEY (article_id) REFERENCES articles(id) ON DELETE CASCADE,
  CONSTRAINT fk_comment_user FOREIGN KEY (user_id) REFERENCES users(id),
  CONSTRAINT fk_comment_parent FOREIGN KEY (parent_id) REFERENCES comments(id) ON DELETE SET NULL,
  CONSTRAINT ck_comment_status CHECK (status IN ('pending','approved','rejected'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='登录用户评论，默认审核后公开';

CREATE TABLE IF NOT EXISTS friend_links (
  id BIGINT NOT NULL AUTO_INCREMENT,
  name VARCHAR(80) NOT NULL,
  url VARCHAR(500) NOT NULL,
  avatar VARCHAR(500) NOT NULL DEFAULT '',
  description VARCHAR(300) NOT NULL DEFAULT '',
  sort INT NOT NULL DEFAULT 0,
  visible TINYINT NOT NULL DEFAULT 1,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id), KEY idx_link_visible (visible,sort,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='管理员维护的友链';

CREATE TABLE IF NOT EXISTS moments (
  id BIGINT NOT NULL AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  content TEXT NOT NULL,
  image_path VARCHAR(500) NOT NULL DEFAULT '',
  location VARCHAR(120) NOT NULL DEFAULT '',
  published TINYINT NOT NULL DEFAULT 1,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id), KEY idx_moment_feed (published,created_at,id),
  CONSTRAINT fk_moment_user FOREIGN KEY (user_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='生活动态';

CREATE TABLE IF NOT EXISTS media_assets (
  id BIGINT NOT NULL AUTO_INCREMENT,
  user_id BIGINT DEFAULT NULL COMMENT 'NULL 为历史归属不确定的资源，禁止用户直接删除',
  path VARCHAR(500) NOT NULL,
  original_name VARCHAR(255) NOT NULL DEFAULT '',
  mime VARCHAR(120) NOT NULL DEFAULT '',
  size_bytes BIGINT NOT NULL DEFAULT 0,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id), UNIQUE KEY uk_media_path (path), KEY idx_media_owner (user_id,created_at),
  CONSTRAINT fk_media_user FOREIGN KEY (user_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='上传资源归属与生命周期';
