# blog-backend

最新更新与迁移注意事项见[更新日志](CHANGELOG.md)。

2026-12-11：文章读取、写入与批量组装已分离。启动此版本前，必须先执行
`database/05_core_blog.sql`、`database/07_article_timeline.sql`，再执行
`database/08_media_backups.sql`；新安装也适用。迁移增加时间线索引及图片字节备份表，
可以重复执行，保留文章与账号内容。启用新版本图片上传前必须完成图片备份表迁移。
运行 `mvn test` 验证读取权限；提供 `DBTEST_URL`、`DBTEST_USER`、`DBTEST_PASSWORD`
时还会执行 MySQL 时间线测试，仅使用连接级临时表。

Spring Boot 3.2、Java 17、MyBatis-Plus 3.5、MySQL 8。提供文章创作、分类、归档、评论审核、友链、生活动态、站点设置、上传与身份认证。

更新日期：2026-10-19。数据库脚本与部署配置现随本仓库发布：[数据库](database/README.md)、[部署示例](deploy/nginx.conf.example)、[验收记录](docs/验收记录.md)、[仓库与验证](docs/仓库与验证.md)。

## 启动

先按 [数据库说明](database/README.md) 初始化或升级数据库，尤其要执行 `database/05_core_blog.sql`。真实配置位于已忽略的 `src/main/resources/application-local.yml`：

```yaml
spring:
  datasource:
    username: root
    password: 你的数据库密码
devlog:
  jwt:
    secret: 至少32位随机密钥
```

```powershell
mvn spring-boot:run
```

默认 8080，公开接口示例 `/api/articles`、`/api/categories`、`/api/statistics`。打包：`mvn package -DskipTests`。真实功能回归使用根目录隔离数据库、HTTP 和浏览器脚本，不执行历史 oauth-verify 脚本清理现有账号数据。

## 配置

| 环境变量 | 用途 |
| --- | --- |
| DB_URL | 完整 JDBC 地址，默认 localhost:3306/blog_db |
| DB_USERNAME / DB_PASSWORD | 数据库账号密码 |
| JWT_SECRET | 至少 32 字节随机签名密钥 |
| SERVER_PORT | 服务端口 |
| DEVLOG_UPLOAD_DIR | 上传目录，生产建议使用持久化绝对路径 |
| DEVLOG_CORS_ALLOWED_ORIGINS | 允许的前端来源，逗号分隔 |
| SPRING_PROFILES_ACTIVE | 生产使用 prod，避免加载本机 local 文件 |
| GITHUB_CLIENT_ID / GITHUB_CLIENT_SECRET / GITHUB_REDIRECT_URI | 可选 GitHub OAuth，回调指向前端 |

应用默认启用 local profile，本机 YAML 中的具体值可能优先于 application.yml 中的占位符；生产切换 prod，并显式提供环境变量。

## 分层和权限

Controller 负责请求参数与响应，Service 负责权限与业务，Mapper/JdbcTemplate 负责持久化。JSON 延续 snake_case，分页统一 `list/total/page/size/total_pages`。异常返回实际 HTTP 400/401/403/404/409/429。

- `JwtInterceptor` 检查签名并读取数据库中当前账号状态和角色；READER 不能调用 `/api/author/**`。
- `/api/member/**` 对所有有效登录用户开放，用于提交评论；审核、分类、友链、动态与站点设置还要求 ADMIN。
- AUTHOR 和 ADMIN 的文章操作均校验作者归属；管理员可维护全站标签与社区资源。
- 新注册及新 GitHub 账号为 READER，已有账号角色保留。GitHub 绑定/解绑沿用原实现。
- 评论默认待审核，管理员直接评论为通过；回复仅限同篇已通过评论，基础限流为每账号每分钟 5 条。
- 上传登记 media_assets；图片同时保存磁盘文件、原始字节 BLOB 与 SHA-256，元数据和 BLOB 同事务提交。
- 图片入库失败会回滚并移除刚写的磁盘文件；普通附件仍使用原磁盘与元数据流程。
- 删除检查归属和引用，删除文章后在事务提交成功后独立事务清理无引用资源；资源删除时级联清除对应图片备份。
- 创作卡片通过 `/api/author/creative-cards` 读取和维护，仅对当前作者本人可见；新增功能前先执行 `database/09_creative_cards.sql`。

## 创作航线接口

`GET /api/author/creative-cards` 的 `data` 是按最近更新时间倒序排列的卡片数组，每个作者最多保留 200 张。
`POST /api/author/creative-cards` 新建，`PUT /api/author/creative-cards/{id}` 全量更新，`DELETE` 同一路径移除。
写入字段为 `title`（必填，最多 160 字）、`note`（最多 4000 字）、`stage`（必填，`question / experiment / writing / revisit`）、
可空 `article_id` 和 `review_at`（`yyyy-MM-dd HH:mm:ss`）。不传后两项即清除关联/回访日期；不接受客户端指定作者。
关联文章必须属于当前作者且未删除；返回的 `article_title / article_slug / article_status` 用于跳转，已删除关联不再显示这些资料。
所有调用均要求 AUTHOR / ADMIN；卡片 ID 不属于当前作者时返回 404。

接口回归使用 Node 22 执行 `node tools/creative-cards-check.cjs`。从环境读取 `DEVLOG_API_URL`
（默认 `http://127.0.0.1:18180/api`）、`DEVLOG_ADMIN_EMAIL`、`DEVLOG_ADMIN_PASSWORD`，不内置或打印凭据。
检查只操作本次随机 `__creative_check_` 前缀标记的临时卡片，并在 finally 清理；会读取现有本人文章验证关联，不读取公开详情、不改动文章。

新增接口清单、表关系与兼容性说明见 [核心博客重构说明](docs/核心博客重构说明.md)。本地文件存储和 OAuth state 内存存储面向单实例；多实例部署需共享文件存储和 state 存储。
