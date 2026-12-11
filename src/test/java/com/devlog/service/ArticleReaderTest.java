package com.devlog.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.devlog.common.exception.BusinessException;
import com.devlog.dto.ArticleQuery;
import com.devlog.entity.Article;
import com.devlog.mapper.ArticleMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ArticleReaderTest {
    @Mock ArticleMapper mapper;
    @Mock ArticleAssembler assembler;
    @InjectMocks ArticleReader reader;

    @Test void publicQueryCannotSelectDraftsOrAnAuthorAndDoesNotMutateInput() {
        ArticleQuery input = new ArticleQuery();
        input.setStatus("draft"); input.setAuthorId(42L);
        input.setPage(-1); input.setSize(5000); input.setKeyword("  Java  ");
        Page<Article> page = new Page<>(1, 50);
        page.setRecords(List.of());
        when(mapper.selectArticlePage(any(), any())).thenReturn(page);
        reader.pagePublished(input);
        ArgumentCaptor<ArticleQuery> query = ArgumentCaptor.forClass(ArticleQuery.class);
        verify(mapper).selectArticlePage(any(), query.capture());
        assertEquals("published", query.getValue().getStatus());
        assertNull(query.getValue().getAuthorId());
        assertEquals(1, query.getValue().pageOrDefault());
        assertEquals(50, query.getValue().sizeOrDefault());
        assertEquals("Java", query.getValue().getKeyword());
        assertEquals("draft", input.getStatus());
        assertEquals(42L, input.getAuthorId());
    }

    @Test void draftCannotBeReadOrCountedThroughPublicDetail() {
        Article draft = new Article(); draft.setId(1L); draft.setStatus("draft");
        when(mapper.selectDetailBySlug("private")).thenReturn(draft);
        assertThrows(BusinessException.class, () -> reader.readPublished("private", true));
        verify(mapper, never()).incrementViews(anyLong());
        verifyNoInteractions(assembler);
    }

    @Test void derivedReadsDoNotIncreaseViews() {
        Article article = new Article(); article.setId(1L);
        article.setStatus("published"); article.setViews(8);
        when(mapper.selectDetailBySlug("public")).thenReturn(article);
        assertEquals(8, reader.readPublished("public", false).getViews());
        verify(mapper, never()).incrementViews(anyLong());
    }

    @Test void directReadCountsOnceAndReturnsTheNewCount() {
        Article article = new Article(); article.setId(1L);
        article.setStatus("published"); article.setViews(8);
        when(mapper.selectDetailBySlug("public")).thenReturn(article);
        assertEquals(9, reader.readPublished("public", true).getViews());
        verify(mapper).incrementViews(1L);
    }

    @Test void missingArticleIsRejected() {
        assertThrows(BusinessException.class, () -> reader.readPublished("missing", false));
        verifyNoInteractions(assembler);
    }
}
