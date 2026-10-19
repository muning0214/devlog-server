package com.devlog.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.devlog.common.PageResult;
import com.devlog.common.exception.BusinessException;
import com.devlog.common.jwt.CurrentUser;
import com.devlog.dto.CommunityDTO.*;
import com.devlog.entity.*;
import com.devlog.mapper.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
public class CommunityService {
    private final JdbcTemplate jdbc;
    private final CategoryMapper categories;
    private final CommentMapper comments;
    private final FriendLinkMapper links;
    private final MomentMapper moments;
    private final ArticleMapper articles;
    private final StorageService storage;

    public static void requireAdmin() {
        if (!"ADMIN".equals(CurrentUser.require().role())) {
            throw BusinessException.forbidden("此操作需要站点管理员权限");
        }
    }

    public Map<String, Object> statistics(boolean author) {
        String filter = author ? " AND user_id = ?" : " AND status = 'published'";
        Object[] args = author ? new Object[]{CurrentUser.requireId()} : new Object[]{};
        Map<String, Object> result = new LinkedHashMap<>(jdbc.queryForMap(
            "SELECT COUNT(*) AS articles, COALESCE(SUM(views),0) AS views, " +
            "COALESCE(SUM(status = 'draft'),0) AS drafts FROM articles WHERE deleted = 0" + filter, args));
        result.put("categories", jdbc.queryForObject("SELECT COUNT(*) FROM categories", Long.class));
        result.put("tags", jdbc.queryForObject("SELECT COUNT(*) FROM tags WHERE deleted = 0", Long.class));
        result.put("comments", jdbc.queryForObject("SELECT COUNT(*) FROM comments c JOIN articles a ON a.id=c.article_id WHERE c.status='approved' AND a.status='published' AND a.deleted=0", Long.class));
        if (author && "ADMIN".equals(CurrentUser.require().role())) {
            result.put("pending_comments", jdbc.queryForObject("SELECT COUNT(*) FROM comments WHERE status='pending'", Long.class));
        }
        return result;
    }

    public List<Map<String, Object>> categoryList() {
        return jdbc.queryForList("""
            SELECT c.id,c.name,c.slug,c.description,c.sort,COUNT(a.id) AS article_count
            FROM categories c LEFT JOIN articles a ON a.category_id=c.id AND a.deleted=0 AND a.status='published'
            GROUP BY c.id,c.name,c.slug,c.description,c.sort ORDER BY c.sort,c.id
            """);
    }

    @Transactional
    public Category saveCategory(Long id, CategoryInput dto) {
        requireAdmin();
        Category item = id == null ? new Category() : categories.selectById(id);
        if (item == null) throw BusinessException.notFound("分类不存在");
        item.setName(dto.name().trim()); item.setSlug(dto.slug());
        item.setDescription(Objects.toString(dto.description(), "").trim());
        item.setSort(dto.sort() == null ? 0 : dto.sort());
        if (id == null) categories.insert(item); else categories.updateById(item);
        return item;
    }

    @Transactional
    public void deleteCategory(Long id) {
        requireAdmin();
        if (categories.selectById(id) == null) throw BusinessException.notFound("分类不存在");
        jdbc.update("UPDATE articles SET category_id=NULL WHERE category_id=?", id);
        categories.deleteById(id);
    }

    public PageResult<Map<String, Object>> archives(int page, int size) {
        int p = Math.max(1, page), s = Math.max(1, Math.min(50, size));
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM articles WHERE deleted=0 AND status='published'", Long.class);
        var rows = jdbc.queryForList("""
            SELECT a.id,a.title,a.slug,a.summary,a.cover_path,a.reading_minutes,a.views,
            COALESCE(a.published_at,a.created_at) AS published_at,c.name AS category_name
            FROM articles a LEFT JOIN categories c ON c.id=a.category_id
            WHERE a.deleted=0 AND a.status='published'
            ORDER BY COALESCE(a.published_at,a.created_at) DESC,a.id DESC LIMIT ? OFFSET ?
            """, s, (long)(p - 1) * s);
        return PageResult.of(rows, total == null ? 0 : total, p, s);
    }

    public List<FriendLink> linkList(boolean manage) {
        if (manage) requireAdmin();
        return links.selectList(Wrappers.<FriendLink>lambdaQuery()
            .eq(!manage, FriendLink::getVisible, true).orderByAsc(FriendLink::getSort, FriendLink::getId));
    }

    public static String httpUrl(String value, boolean optional) {
        if (value == null || value.isBlank()) {
            if (optional) return "";
            throw BusinessException.badRequest("请输入网址");
        }
        try {
            URI uri = URI.create(value.trim());
            if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null || uri.getUserInfo() != null) throw new IllegalArgumentException();
            return uri.toASCIIString();
        } catch (IllegalArgumentException e) { throw BusinessException.badRequest("网址必须是有效的 HTTP 或 HTTPS 地址"); }
    }

    public FriendLink saveLink(Long id, LinkInput dto) {
        requireAdmin();
        FriendLink item = id == null ? new FriendLink() : links.selectById(id);
        if (item == null) throw BusinessException.notFound("友链不存在");
        item.setName(dto.name().trim()); item.setUrl(httpUrl(dto.url(), false));
        item.setAvatar(httpUrl(dto.avatar(), true)); item.setDescription(Objects.toString(dto.description(), "").trim());
        item.setSort(dto.sort() == null ? 0 : dto.sort()); item.setVisible(!Boolean.FALSE.equals(dto.visible()));
        if (id == null) links.insert(item); else links.updateById(item);
        return item;
    }

    public void deleteLink(Long id) { requireAdmin(); if (links.deleteById(id) == 0) throw BusinessException.notFound("友链不存在"); }

    public PageResult<Moment> momentList(int page, int size, boolean manage) {
        if (manage) requireAdmin();
        var result = moments.selectPage(new Page<Moment>(Math.max(1,page), Math.max(1,Math.min(30,size))),
            Wrappers.<Moment>lambdaQuery().eq(!manage, Moment::getPublished, true).orderByDesc(Moment::getCreatedAt, Moment::getId));
        return PageResult.of(result.getRecords(), result.getTotal(), result.getCurrent(), result.getSize());
    }

    public Moment saveMoment(Long id, MomentInput dto) {
        requireAdmin();
        Moment item = id == null ? new Moment() : moments.selectById(id);
        if (item == null) throw BusinessException.notFound("动态不存在");
        storage.validateReference(dto.imagePath(), CurrentUser.requireId(), item.getImagePath());
        item.setUserId(CurrentUser.requireId()); item.setContent(dto.content().trim());
        item.setImagePath(Objects.toString(dto.imagePath(), "")); item.setLocation(Objects.toString(dto.location(), "").trim());
        item.setPublished(!Boolean.FALSE.equals(dto.published()));
        if (id == null) moments.insert(item); else moments.updateById(item);
        return item;
    }

    public void deleteMoment(Long id) { requireAdmin(); if (moments.deleteById(id) == 0) throw BusinessException.notFound("动态不存在"); }

    private Article publishedArticle(String slug) {
        Article article = articles.selectDetailBySlug(slug);
        if (article == null || !"published".equals(article.getStatus())) throw BusinessException.notFound("文章不存在");
        return article;
    }

    public PageResult<Map<String, Object>> commentList(String slug, String status, int page, int size, boolean manage) {
        if (manage) requireAdmin();
        Long articleId = manage ? null : publishedArticle(slug).getId();
        List<Object> args = new ArrayList<>();
        String where = " WHERE a.deleted=0";
        if (articleId != null) { where += " AND c.article_id=? AND a.status='published'"; args.add(articleId); }
        String filter = manage ? status : "approved";
        if (filter != null && !filter.isBlank()) { where += " AND c.status=?"; args.add(filter); }
        String from = " FROM comments c JOIN articles a ON a.id=c.article_id JOIN users u ON u.id=c.user_id";
        Long total = jdbc.queryForObject("SELECT COUNT(*)" + from + where, Long.class, args.toArray());
        int p = Math.max(1,page), s = Math.max(1,Math.min(50,size));
        args.add(s); args.add((long)(p-1)*s);
        var rows = jdbc.queryForList("SELECT c.id,c.article_id,c.parent_id,c.content,c.status,c.created_at,u.nickname AS author_name,a.title AS article_title,a.slug AS article_slug" +
            from + where + " ORDER BY c.created_at DESC,c.id DESC LIMIT ? OFFSET ?", args.toArray());
        return PageResult.of(rows,total == null ? 0 : total,p,s);
    }

    @Transactional
    public Comment addComment(String slug, CommentInput dto) {
        Article article = publishedArticle(slug);
        if (Boolean.FALSE.equals(article.getAllowComments())) throw BusinessException.forbidden("这篇文章暂不开放评论");
        Long uid = CurrentUser.requireId();
        Long recent = comments.selectCount(Wrappers.<Comment>lambdaQuery().eq(Comment::getUserId,uid)
            .ge(Comment::getCreatedAt, LocalDateTime.now().minusMinutes(1)));
        if (recent >= 5) throw new BusinessException(429,"评论发送过于频繁，请稍后再试");
        if (dto.parentId() != null) {
            Comment parent = comments.selectById(dto.parentId());
            if (parent == null || !article.getId().equals(parent.getArticleId()) || !"approved".equals(parent.getStatus())) {
                throw BusinessException.badRequest("回复的评论不存在或尚未公开");
            }
        }
        String content = dto.content().trim();
        if (content.length() < 2) throw BusinessException.badRequest("请至少输入两个有效字符");
        Comment item = new Comment(); item.setArticleId(article.getId()); item.setUserId(uid);
        item.setParentId(dto.parentId()); item.setContent(content);
        item.setStatus("ADMIN".equals(CurrentUser.require().role()) ? "approved" : "pending");
        comments.insert(item);
        return item;
    }

    public void moderate(Long id, ModerationInput dto) {
        requireAdmin();
        if (comments.selectById(id) == null) throw BusinessException.notFound("评论不存在");
        Comment patch = new Comment(); patch.setId(id); patch.setStatus(dto.status()); comments.updateById(patch);
    }

    public void deleteComment(Long id) {
        requireAdmin();
        if (comments.deleteById(id) == 0) throw BusinessException.notFound("评论不存在");
    }
}
