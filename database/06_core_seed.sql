-- 新安装的可选栏目初始数据。已有数据库无需执行，不覆盖现有文章分类和站点设置。
INSERT IGNORE INTO categories (id,name,slug,description,sort) VALUES
  (1,'技术手记','engineering','把复杂问题拆开，把每一次探索写下来。',10),
  (2,'生活随笔','life','日常里的微小闪光，都值得被记住。',20),
  (3,'阅读与思考','reading','在别人的文字里，遇见自己的答案。',30);
UPDATE articles SET category_id=1 WHERE category_id IS NULL AND slug IN ('detail-route-unify','self-hosted-migration','markdown-pipeline');
UPDATE site_settings SET hero_title='山川有信，代码有诗',hero_subtitle='记录技术的探索，也收藏生活的微光。',
  announcement='欢迎来到我的小小世界。愿这里的文字，与你不期而遇。',footer_text='保持热爱，奔赴山海。'
WHERE id=1 AND hero_title='';
