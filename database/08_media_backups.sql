-- DevLog 007: keep the exact uploaded image bytes alongside disk storage.
-- Run after 05_core_blog.sql. Existing assets and article content are unchanged.
-- Older assets are not backfilled automatically: the original bytes are required.
CREATE TABLE IF NOT EXISTS media_asset_backups (
  asset_id BIGINT NOT NULL,
  sha256 CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  data MEDIUMBLOB NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (asset_id),
  CONSTRAINT fk_media_backup_asset FOREIGN KEY (asset_id)
    REFERENCES media_assets(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='图片原始字节与SHA-256备份';

-- Only record success after the table and foreign key have been created.
INSERT IGNORE INTO schema_migrations(version) VALUES ('007_media_backups');
