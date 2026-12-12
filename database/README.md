# 数据库设计与迁移

MySQL 8.0.16+ 数据模型，13 张业务表与 1 张迁移记录表。图片原始字节独立备份，不影响媒体元数据查询。完整关系图及接口说明见 [核心博客重构说明](../docs/核心博客重构说明.md)。

| 文件 | 作用 |
| --- | --- |
| 01_schema.sql | 全新数据库表结构；不用于给旧表补列 |
| 02_seed.sql | 全新安装的管理员和演示文章 |
| 03_reset.sql | 删除整个旧库的历史工具，本次升级不要执行 |
| 04_oauth.sql | 早期当前项目补充第三方登录表与字段 |
| 05_core_blog.sql | 核心博客增量迁移，可重复执行；不含 USE，须明确选择目标库 |
| 06_core_seed.sql | 新安装可选分类与首屏文案，已有站点不需要执行 |
| 07_article_timeline.sql | 时间线生成列与索引，可重复执行；新版文章查询必须执行 |
| 08_media_backups.sql | 图片原始字节与 SHA-256 备份，可重复执行；新版图片上传必须执行 |
| 09_creative_cards.sql | 作者私有灵感与创作航线，可重复执行，不添加演示卡片 |
| tools/check-entity-mapping.cjs | 真实表列与 Java 持久字段双向比对，排除迁移元数据表 |

## 执行方式

使用 `mysql -u root -p --default-character-set=utf8mb4` 打开客户端后，**全新安装**依次执行：

```sql
SOURCE blog-backend/database/01_schema.sql;
SOURCE blog-backend/database/02_seed.sql;
USE blog_db;
SOURCE blog-backend/database/05_core_blog.sql;
SOURCE blog-backend/database/06_core_seed.sql;
SOURCE blog-backend/database/07_article_timeline.sql;
SOURCE blog-backend/database/08_media_backups.sql;
SOURCE blog-backend/database/09_creative_cards.sql;
```

**已有当前项目数据库**：先备份数据库和上传目录。数据库已具备第三方身份表时，只执行：

```sql
USE blog_db;
SOURCE blog-backend/database/05_core_blog.sql;
SOURCE blog-backend/database/07_article_timeline.sql;
SOURCE blog-backend/database/08_media_backups.sql;
SOURCE blog-backend/database/09_creative_cards.sql;
```

路径以实际部署为准。迁移新增分类、评论、友链、动态、媒体资源表以及文章/站点字段。已有账号、文章正文、标签关联不重置；仅将新用户的列默认角色改为 READER，不影响旧角色。删除分类后文章保留，分类外键设置为 NULL。

MySQL DDL 隐式提交，不能依靠事务自动回滚整个迁移。需要回退时，将备份数据库与旧版前后端配套恢复。不要用 `03_reset.sql` 回退。

## 表与索引

| 表 | 主要关系/约束 |
| --- | --- |
| users | email 唯一；READER / AUTHOR / ADMIN |
| user_identities | provider + provider_user_id 唯一 |
| articles | slug 唯一；category_id 外键；保留软删除与原发布时间索引 |
| categories | slug 唯一；sort 排序 |
| tags | slug 唯一；软删除时释放原标识 |
| article_tags | 文章与标签多对多，物理移除关系 |
| article_attachments | 文章附件元数据；资源由 media_assets 追踪归属 |
| comments | 文章/用户/父评论外键；状态 CHECK；文章列表、审核队列和限流索引 |
| friend_links | visible + sort + id 展示索引 |
| moments | 用户外键；published + created_at + id 索引 |
| media_assets | path 唯一；可空 user_id 保守处理历史归属 |
| media_asset_backups | asset_id 主键及媒体外键；精确 BLOB 字节、SHA-256；删除媒体时级联清除 |
| site_settings | 保留配置，增加首屏、公告、页脚、备案字段 |
| creative_cards | 用户外键；可空文章外键；作者 + 更新时间/阶段索引；四阶段 CHECK |
| schema_migrations | 迁移版本唯一 |

图片仍通过公开 `/uploads/**` 从磁盘提供，数据库 BLOB 用于原图存档和恢复，不随文章查询返回。
升级只建表，不从失效外链臆造原图，也不自动填充历史资源；有原始文件时再导入或补备份。
数据库备份要带二进制数据（例如 `mysqldump --hex-blob`），并继续备份整个上传目录。

## 验证

在两个仓库的共同父目录运行 `node blog-backend/tools/database-check.cjs` 会创建独立的 `devlog_refactor_test_*` 数据库，模拟旧结构并执行两次迁移，验证旧内容保留和实体字段映射。支持 `MYSQL_EXE`、`DB_USERNAME`、`DB_PASSWORD`，密码也可从已有 application-local.yml 读取。不会对原 blog_db 执行更新。

单独运行映射检查时，通过环境变量提供 `DB_NAME`、`DB_USERNAME`、`DB_PASSWORD`，然后执行 `node blog-backend/database/tools/check-entity-mapping.cjs`。脚本内不保存密码。
