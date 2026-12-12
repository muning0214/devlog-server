-- DevLog 008: private creative cards, from a question to a revisited article.
-- Run after 05_core_blog.sql. Does not seed sample cards or alter existing content/accounts.
CREATE TABLE IF NOT EXISTS creative_cards (
  id BIGINT NOT NULL AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  title VARCHAR(160) NOT NULL,
  note TEXT NOT NULL,
  stage VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'question',
  article_id BIGINT NULL,
  review_at DATETIME NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_creative_owner_updated (user_id, updated_at, id),
  KEY idx_creative_owner_stage (user_id, stage, review_at),
  KEY idx_creative_article (article_id),
  CONSTRAINT chk_creative_stage CHECK (stage IN ('question','experiment','writing','revisit')),
  CONSTRAINT fk_creative_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
  CONSTRAINT fk_creative_article FOREIGN KEY (article_id) REFERENCES articles(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='作者私有灵感与创作航线';

INSERT IGNORE INTO schema_migrations(version) VALUES ('008_creative_cards');
