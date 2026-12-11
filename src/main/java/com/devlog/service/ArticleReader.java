package com.devlog.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.devlog.common.PageResult;
import com.devlog.common.exception.BusinessException;
import com.devlog.dto.ArticleQuery;
import com.devlog.entity.Article;
import com.devlog.mapper.ArticleMapper;
import com.devlog.vo.NeighboursVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;
import java.util.List;

/** Public read model. Draft and ownership rules for writes stay in ArticleService. */
@Service
@RequiredArgsConstructor
public class ArticleReader {
    private static final String STATUS_PUBLISHED = "published";
    private final ArticleMapper articleMapper;
    private final ArticleAssembler assembler;

    public PageResult<Article> pagePublished(ArticleQuery input) {
        ArticleQuery query = input.forPublic();
        IPage<Article> page = articleMapper.selectArticlePage(
            new Page<>(query.pageOrDefault(), query.sizeOrDefault()), query);
        assembler.enrich(page.getRecords());
        return PageResult.of(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize());
    }

    /**
     * 访客读详情：草稿对访客不可见。
     *
     * @param countView 是否计入阅读量。只有真正「打开详情页」那一次才该加；
     *                  同一篇文章的 related / neighbours 派生请求必须传 false，
     *                  否则打开一篇文章会把阅读量加好几次。
     */
    public Article readPublished(String slug, boolean countView) {
        Article article = articleMapper.selectDetailBySlug(slug);
        if (article == null || !STATUS_PUBLISHED.equals(article.getStatus())) {
            throw BusinessException.notFound("文章不存在或尚未发布");
        }
        if (countView) {
            articleMapper.incrementViews(article.getId());
            article.setViews((article.getViews() == null ? 0 : article.getViews()) + 1);
        }
        assembler.enrich(List.of(article));
        return article;
    }

    public List<Article> related(Article article, int limit) {
        if (article.getTags() == null || article.getTags().isEmpty()) {
            return List.of();
        }
        int safeLimit = Math.max(1, Math.min(limit, 10));
        List<Article> rows = articleMapper.selectRelated(
                article.getId(), article.getTags().get(0), safeLimit);
        assembler.enrich(rows);
        return rows;
    }

    public NeighboursVO neighbours(Article article) {
        LocalDateTime anchor = article.getPublishedAt() != null
                ? article.getPublishedAt()
                : article.getCreatedAt();
        if (anchor == null) {
            return new NeighboursVO(null, null);
        }
        return new NeighboursVO(
                articleMapper.selectPrevNeighbour(anchor, article.getId()),
                articleMapper.selectNextNeighbour(anchor, article.getId()));
    }
}
