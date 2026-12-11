package com.devlog.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.devlog.entity.Article;
import com.devlog.entity.ArticleAttachment;
import com.devlog.entity.ArticleTag;
import com.devlog.entity.Tag;
import com.devlog.mapper.ArticleAttachmentMapper;
import com.devlog.mapper.ArticleTagMapper;
import com.devlog.mapper.TagMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Batch assembly shared by article lists and details. */
@Service
@RequiredArgsConstructor
public class ArticleAssembler {
    private final ArticleTagMapper articleTagMapper;
    private final ArticleAttachmentMapper attachmentMapper;
    private final TagMapper tagMapper;

    /** 给整页文章补上标签与附件，两次批量查询覆盖全部行，没有 N+1 */
    public void enrich(List<Article> articles) {
        if (articles == null || articles.isEmpty()) {
            return;
        }
        List<Long> ids = articles.stream()
                .map(Article::getId)
                .filter(Objects::nonNull)
                .toList();
        if (ids.isEmpty()) {
            return;
        }

        List<ArticleTag> links = articleTagMapper.selectList(
                Wrappers.<ArticleTag>lambdaQuery().in(ArticleTag::getArticleId, ids));
        Map<Long, List<Long>> tagIdsByArticle = new HashMap<>();
        Set<Long> allTagIds = new LinkedHashSet<>();
        for (ArticleTag link : links) {
            tagIdsByArticle.computeIfAbsent(link.getArticleId(), k -> new ArrayList<>()).add(link.getTagId());
            allTagIds.add(link.getTagId());
        }

        Map<Long, String> slugByTagId = new HashMap<>();
        if (!allTagIds.isEmpty()) {
            for (Tag tag : tagMapper.selectBatchIds(allTagIds)) {
                slugByTagId.put(tag.getId(), tag.getSlug());
            }
        }

        List<ArticleAttachment> attachments = attachmentMapper.selectList(
                Wrappers.<ArticleAttachment>lambdaQuery()
                        .in(ArticleAttachment::getArticleId, ids)
                        .orderByAsc(ArticleAttachment::getSort)
                        .orderByAsc(ArticleAttachment::getId));
        Map<Long, List<Article.Attachment>> attachmentsByArticle = new HashMap<>();
        for (ArticleAttachment row : attachments) {
            attachmentsByArticle
                    .computeIfAbsent(row.getArticleId(), k -> new ArrayList<>())
                    .add(new Article.Attachment(row.getName(), row.getPath(), row.getSizeBytes(), row.getMime()));
        }

        for (Article article : articles) {
            List<Long> tagIds = tagIdsByArticle.getOrDefault(article.getId(), List.of());
            article.setTags(tagIds.stream()
                    .map(slugByTagId::get)
                    .filter(Objects::nonNull)
                    .toList());
            article.setAttachments(attachmentsByArticle.getOrDefault(article.getId(), List.of()));
        }
    }
}
