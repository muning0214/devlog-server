-- DevLog 核心博客增量迁移。适用于当前 01_schema/04_oauth 版本。
-- 执行前备份；不删除或重写现有账号、文章正文、标签或站点信息。
-- 不含 USE，数据库由 mysql 命令的 --database 参数显式选择。
-- 只改变未来插入时的默认值，不改变任何已有账号权限。
ALTER TABLE users ALTER COLUMN role SET DEFAULT 'READER';

-- BEGIN NEW TABLES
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
-- END NEW TABLES

-- MySQL 8 的兼容方式：先查 information_schema，再决定是否执行 ALTER。
DELIMITER $$
DROP PROCEDURE IF EXISTS devlog_core_add_column$$
CREATE PROCEDURE devlog_core_add_column(IN tbl VARCHAR(64),IN col VARCHAR(64),IN definition TEXT)
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=tbl AND column_name=col) THEN
    SET @devlog_ddl=CONCAT('ALTER TABLE `',tbl,'` ADD COLUMN `',col,'` ',definition);
    PREPARE stmt FROM @devlog_ddl;
    EXECUTE stmt;
    DEALLOCATE PREPARE stmt;
  END IF;
END$$
CALL devlog_core_add_column('articles','category_id','BIGINT DEFAULT NULL')$$
CALL devlog_core_add_column('articles','allow_comments','TINYINT NOT NULL DEFAULT 1')$$
CALL devlog_core_add_column('site_settings','hero_title','VARCHAR(120) NOT NULL DEFAULT ''''')$$
CALL devlog_core_add_column('site_settings','hero_subtitle','VARCHAR(300) NOT NULL DEFAULT ''''')$$
CALL devlog_core_add_column('site_settings','hero_image','VARCHAR(500) NOT NULL DEFAULT ''''')$$
CALL devlog_core_add_column('site_settings','announcement','VARCHAR(500) NOT NULL DEFAULT ''''')$$
CALL devlog_core_add_column('site_settings','footer_text','VARCHAR(300) NOT NULL DEFAULT ''''')$$
CALL devlog_core_add_column('site_settings','icp','VARCHAR(80) NOT NULL DEFAULT ''''')$$
DROP PROCEDURE devlog_core_add_column$$
DROP PROCEDURE IF EXISTS devlog_core_add_category_fk$$
CREATE PROCEDURE devlog_core_add_category_fk()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='articles' AND index_name='idx_article_category') THEN
    ALTER TABLE articles ADD INDEX idx_article_category(category_id,deleted,status,published_at);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.referential_constraints WHERE constraint_schema=DATABASE() AND constraint_name='fk_article_category') THEN
    ALTER TABLE articles ADD CONSTRAINT fk_article_category FOREIGN KEY(category_id) REFERENCES categories(id) ON DELETE SET NULL;
  END IF;
END$$
CALL devlog_core_add_category_fk()$$
DROP PROCEDURE devlog_core_add_category_fk$$
DELIMITER ;

-- 只登记可确认的历史封面/附件，不移动或删除任何磁盘文件。
-- 同一路径属于多个账号时 user_id 留 NULL，避免误归属。
INSERT IGNORE INTO media_assets (user_id,path,original_name,mime,size_bytes)
SELECT IF(COUNT(DISTINCT x.user_id)=1,MIN(x.user_id),NULL),x.path,MAX(x.name),MAX(x.mime),MAX(x.size_bytes)
FROM (
  SELECT user_id,cover_path AS path,'' AS name,'' AS mime,0 AS size_bytes
  FROM articles WHERE cover_path IS NOT NULL AND cover_path REGEXP '^(covers|images|avatars|attachments)/[A-Za-z0-9._-]+$'
  UNION ALL
  SELECT a.user_id,f.path,f.name,f.mime,f.size_bytes FROM article_attachments f JOIN articles a ON a.id=f.article_id
  WHERE f.path REGEXP '^(covers|images|avatars|attachments)/[A-Za-z0-9._-]+$'
) x JOIN users u ON u.id=x.user_id GROUP BY x.path;

CREATE TABLE IF NOT EXISTS schema_migrations (
  version VARCHAR(80) NOT NULL PRIMARY KEY,
  applied_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
INSERT IGNORE INTO schema_migrations(version) VALUES ('005_core_blog');
