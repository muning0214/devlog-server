-- DevLog 006: deterministic, indexed article timelines.
-- Run after 05_core_blog.sql. No content or account data is rewritten.
-- sort_at is derived by MySQL; it is never written by the application.
DELIMITER $$
DROP PROCEDURE IF EXISTS devlog_timeline_upgrade$$
CREATE PROCEDURE devlog_timeline_upgrade()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns
    WHERE table_schema=DATABASE() AND table_name='articles' AND column_name='sort_at') THEN
    ALTER TABLE articles ADD COLUMN sort_at DATETIME
      GENERATED ALWAYS AS (COALESCE(published_at, created_at)) VIRTUAL;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.statistics
    WHERE table_schema=DATABASE() AND table_name='articles' AND index_name='idx_article_timeline') THEN
    ALTER TABLE articles ADD INDEX idx_article_timeline
      (deleted, status, featured DESC, sort_at DESC, id DESC);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.statistics
    WHERE table_schema=DATABASE() AND table_name='articles' AND index_name='idx_article_neighbours') THEN
    ALTER TABLE articles ADD INDEX idx_article_neighbours
      (deleted, status, sort_at DESC, id DESC);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.statistics
    WHERE table_schema=DATABASE() AND table_name='articles' AND index_name='idx_article_author_timeline') THEN
    ALTER TABLE articles ADD INDEX idx_article_author_timeline
      (user_id, deleted, status, featured DESC, sort_at DESC, id DESC);
  END IF;
END$$
CALL devlog_timeline_upgrade()$$
DROP PROCEDURE devlog_timeline_upgrade$$
DELIMITER ;
-- Only mark success after every DDL statement has completed.
INSERT IGNORE INTO schema_migrations(version) VALUES ('006_article_timeline');
