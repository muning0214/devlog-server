package com.devlog.service;

import com.devlog.common.exception.BusinessException;
import com.devlog.common.jwt.CurrentUser;
import com.devlog.dto.CreativeCardSaveDTO;
import com.devlog.entity.CreativeCard;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Statement;
import java.util.List;
import java.util.Objects;

/** Private work-in-progress notes. Every read and mutation includes the authenticated author. */
@Service
@RequiredArgsConstructor
public class CreativeCardService {
    private final JdbcTemplate jdbc;
    private static final RowMapper<CreativeCard> ROW_MAPPER =
            new BeanPropertyRowMapper<>(CreativeCard.class);
    private static final String SELECT = """
            SELECT c.id,c.user_id,c.title,c.note,c.stage,c.article_id,c.review_at,c.created_at,c.updated_at,
                   a.title AS article_title,a.slug AS article_slug,a.status AS article_status
            FROM creative_cards c
            LEFT JOIN articles a ON a.id=c.article_id AND a.user_id=c.user_id AND a.deleted=0
            """;

    public List<CreativeCard> list() {
        Long userId = requireAuthor();
        return jdbc.query(SELECT + " WHERE c.user_id=? ORDER BY c.updated_at DESC,c.id DESC LIMIT 200",
                ROW_MAPPER, userId);
    }

    @Transactional(rollbackFor = Exception.class)
    public CreativeCard create(CreativeCardSaveDTO dto) {
        Long userId = requireAuthor();
        // Lock one existing author row so concurrent creates cannot exceed the visible-card limit.
        jdbc.queryForObject("SELECT id FROM users WHERE id=? FOR UPDATE", Long.class, userId);
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM creative_cards WHERE user_id=?", Long.class, userId);
        if (count != null && count >= 200) {
            throw BusinessException.badRequest("创作卡片已达 200 张，请先整理不再需要的卡片");
        }
        requireOwnedArticle(dto.articleId(), userId);
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO creative_cards(user_id,title,note,stage,article_id,review_at)
                    VALUES (?,?,?,?,?,?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, userId);
            statement.setString(2, dto.title().trim());
            statement.setString(3, Objects.toString(dto.note(), "").trim());
            statement.setString(4, dto.stage());
            statement.setObject(5, dto.articleId());
            // DATETIME is a wall-clock value. JDBC 4.2 keeps it zone-free even on a UTC JVM.
            statement.setObject(6, dto.reviewAt());
            return statement;
        }, keys);
        Number id = keys.getKey();
        if (id == null) throw new IllegalStateException("Creative card insert did not return an id");
        return requireOwned(id.longValue(), userId);
    }

    @Transactional(rollbackFor = Exception.class)
    public CreativeCard update(Long id, CreativeCardSaveDTO dto) {
        Long userId = requireAuthor();
        requireOwned(id, userId);
        requireOwnedArticle(dto.articleId(), userId);
        int affected = jdbc.update("""
                UPDATE creative_cards SET title=?,note=?,stage=?,article_id=?,review_at=?
                WHERE id=? AND user_id=?
                """, dto.title().trim(), Objects.toString(dto.note(), "").trim(), dto.stage(),
                dto.articleId(), dto.reviewAt(), id, userId);
        if (affected == 0) throw BusinessException.notFound("创作卡片不存在或已被移除");
        return requireOwned(id, userId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        Long userId = requireAuthor();
        if (jdbc.update("DELETE FROM creative_cards WHERE id=? AND user_id=?", id, userId) == 0) {
            throw BusinessException.notFound("创作卡片不存在或已被移除");
        }
    }

    private CreativeCard requireOwned(Long id, Long userId) {
        List<CreativeCard> rows = jdbc.query(SELECT + " WHERE c.id=? AND c.user_id=?", ROW_MAPPER, id, userId);
        if (rows.isEmpty()) throw BusinessException.notFound("创作卡片不存在或已被移除");
        return rows.get(0);
    }

    private void requireOwnedArticle(Long articleId, Long userId) {
        if (articleId == null) return;
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM articles WHERE id=? AND user_id=? AND deleted=0", Long.class,
                articleId, userId);
        if (count == null || count != 1) {
            throw BusinessException.badRequest("只能关联自己的有效文章");
        }
    }

    private static Long requireAuthor() {
        var user = CurrentUser.require();
        if (!"ADMIN".equals(user.role()) && !"AUTHOR".equals(user.role())) {
            throw BusinessException.forbidden("此操作需要作者权限");
        }
        return user.id();
    }

}
