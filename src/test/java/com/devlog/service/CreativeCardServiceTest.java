package com.devlog.service;

import com.devlog.common.exception.BusinessException;
import com.devlog.common.jwt.CurrentUser;
import com.devlog.dto.CreativeCardSaveDTO;
import com.devlog.entity.CreativeCard;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.validation.Validation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.KeyHolder;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CreativeCardServiceTest {
    @Mock JdbcTemplate jdbc;
    @InjectMocks CreativeCardService service;

    @BeforeEach void author() {
        CurrentUser.set(new CurrentUser.Principal(7L, "author@example.test", "作者", "AUTHOR"));
    }

    @AfterEach void clear() { CurrentUser.clear(); }

    @Test void readerCannotReadOrMutateCreativeCards() {
        CurrentUser.set(new CurrentUser.Principal(8L, "reader@example.test", "读者", "READER"));
        assertEquals(403, assertThrows(BusinessException.class, service::list).getCode());
        assertEquals(403, assertThrows(BusinessException.class, () -> service.create(input(null))).getCode());
        assertEquals(403, assertThrows(BusinessException.class, () -> service.update(1L, input(null))).getCode());
        assertEquals(403, assertThrows(BusinessException.class, () -> service.delete(1L)).getCode());
        verifyNoInteractions(jdbc);
    }

    @Test void anonymousCannotListCards() {
        CurrentUser.clear();
        assertEquals(401, assertThrows(BusinessException.class, service::list).getCode());
        verifyNoInteractions(jdbc);
    }

    @Test void listingUsesOnlyCurrentAuthorAndBoundedResult() {
        service.list();
        verify(jdbc).query(contains("WHERE c.user_id=? ORDER BY c.updated_at DESC,c.id DESC LIMIT 200"),
                any(RowMapper.class), eq(7L));
    }

    @Test void cardNotOwnedByCallerCannotBeUpdated() {
        when(jdbc.query(anyString(), any(RowMapper.class), eq(91L), eq(7L))).thenReturn(List.of());
        assertEquals(404, assertThrows(BusinessException.class, () -> service.update(91L, input(null))).getCode());
        verify(jdbc).query(contains("WHERE c.id=? AND c.user_id=?"), any(RowMapper.class), eq(91L), eq(7L));
        verifyNoMoreInteractions(jdbc);
    }

    @Test void anotherAuthorsOrDeletedArticleCannotBeLinked() {
        when(jdbc.query(anyString(), any(RowMapper.class), eq(91L), eq(7L))).thenReturn(List.of(card()));
        when(jdbc.queryForObject(contains("FROM articles WHERE id=? AND user_id=? AND deleted=0"),
                eq(Long.class), eq(22L), eq(7L))).thenReturn(0L);
        assertEquals(400, assertThrows(BusinessException.class, () -> service.update(91L, input(22L))).getCode());
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test void updateCanClearAssociationAndReminderAndStaysOwnerScoped() {
        when(jdbc.query(anyString(), any(RowMapper.class), eq(91L), eq(7L))).thenReturn(List.of(card()));
        when(jdbc.update(anyString(), eq("问题"), eq("实验笔记"), eq("experiment"),
                isNull(), isNull(), eq(91L), eq(7L))).thenReturn(1);
        CreativeCard updated = service.update(91L, new CreativeCardSaveDTO(" 问题 ", " 实验笔记 ",
                "experiment", null, null));
        assertEquals(91L, updated.getId());
        verify(jdbc).update(contains("WHERE id=? AND user_id=?"), eq("问题"), eq("实验笔记"),
                eq("experiment"), isNull(), isNull(), eq(91L), eq(7L));
    }

    @Test void deleteDoesNotAllowDeletingAnotherAuthorsCard() {
        assertEquals(404, assertThrows(BusinessException.class, () -> service.delete(91L)).getCode());
        verify(jdbc).update("DELETE FROM creative_cards WHERE id=? AND user_id=?", 91L, 7L);
    }

    @Test void fullInboxRejectsNewCardsBeforeAnyInsert() {
        when(jdbc.queryForObject("SELECT id FROM users WHERE id=? FOR UPDATE", Long.class, 7L)).thenReturn(7L);
        when(jdbc.queryForObject("SELECT COUNT(*) FROM creative_cards WHERE user_id=?", Long.class, 7L)).thenReturn(200L);
        assertEquals(400, assertThrows(BusinessException.class, () -> service.create(input(null))).getCode());
        verify(jdbc, never()).update(any(PreparedStatementCreator.class), any(KeyHolder.class));
    }

    @Test void creationBindsReviewWallClockDirectlyEvenWhenJvmUsesUtc() throws Exception {
        TimeZone originalZone = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
            LocalDateTime review = LocalDateTime.of(2027, 1, 2, 18, 30);
            Connection connection = mock(Connection.class);
            PreparedStatement statement = mock(PreparedStatement.class);
            when(connection.prepareStatement(anyString(), eq(Statement.RETURN_GENERATED_KEYS))).thenReturn(statement);
            when(jdbc.queryForObject("SELECT id FROM users WHERE id=? FOR UPDATE", Long.class, 7L)).thenReturn(7L);
            when(jdbc.queryForObject("SELECT COUNT(*) FROM creative_cards WHERE user_id=?", Long.class, 7L)).thenReturn(0L);
            when(jdbc.query(anyString(), any(RowMapper.class), eq(91L), eq(7L))).thenReturn(List.of(card()));
            when(jdbc.update(any(PreparedStatementCreator.class), any(KeyHolder.class))).thenAnswer(invocation -> {
                PreparedStatementCreator creator = invocation.getArgument(0);
                KeyHolder keys = invocation.getArgument(1);
                creator.createPreparedStatement(connection);
                keys.getKeyList().add(Map.of("id", 91L));
                return 1;
            });
            service.create(new CreativeCardSaveDTO("回访", "保留上海墙上时间", "revisit", null, review));
            verify(statement).setObject(6, review);
            verify(statement, never()).setTimestamp(anyInt(), any(Timestamp.class));
        } finally {
            TimeZone.setDefault(originalZone);
        }
    }

    @Test void updatePassesLocalDateTimeToJdbcWithoutEpochConversionOnUtcJvm() {
        TimeZone originalZone = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
            LocalDateTime review = LocalDateTime.of(2027, 1, 2, 18, 30);
            when(jdbc.query(anyString(), any(RowMapper.class), eq(91L), eq(7L))).thenReturn(List.of(card()));
            when(jdbc.update(anyString(), eq("回访"), eq("上海时间"), eq("revisit"),
                    isNull(), same(review), eq(91L), eq(7L))).thenReturn(1);
            service.update(91L, new CreativeCardSaveDTO("回访", "上海时间", "revisit", null, review));
            verify(jdbc).update(contains("WHERE id=? AND user_id=?"), eq("回访"), eq("上海时间"),
                    eq("revisit"), isNull(), same(review), eq(91L), eq(7L));
        } finally {
            TimeZone.setDefault(originalZone);
        }
    }

    @Test void inputValidationEnforcesStagesLimitsAndValidArticleIds() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            assertTrue(validator.validate(input(null)).isEmpty());
            assertFalse(validator.validate(new CreativeCardSaveDTO(" ", "", "question", null, null)).isEmpty());
            assertFalse(validator.validate(new CreativeCardSaveDTO("题".repeat(161), "", "question", null, null)).isEmpty());
            assertFalse(validator.validate(new CreativeCardSaveDTO("问题", "记".repeat(4001), "question", null, null)).isEmpty());
            assertFalse(validator.validate(new CreativeCardSaveDTO("问题", "", "published", null, null)).isEmpty());
            assertFalse(validator.validate(new CreativeCardSaveDTO("问题", "", "question", -1L, null)).isEmpty());
            assertTrue(validator.validate(new CreativeCardSaveDTO("回访", "", "revisit", 5L,
                    LocalDateTime.of(2026, 12, 12, 12, 0))).isEmpty());
        }
    }

    @Test void snakeCasePayloadAndReviewDateRoundTripWithoutTimezoneConversion() throws Exception {
        var mapper = JsonMapper.builder().addModule(new JavaTimeModule())
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE).build();
        var dto = mapper.readValue("""
                {"title":"回访旧方案","note":"重新验证","stage":"revisit",
                 "article_id":22,"review_at":"2026-12-24 18:30:00"}
                """, CreativeCardSaveDTO.class);
        assertEquals(22L, dto.articleId());
        assertEquals(LocalDateTime.of(2026, 12, 24, 18, 30), dto.reviewAt());
        CreativeCard card = card();
        card.setReviewAt(dto.reviewAt());
        assertEquals("2026-12-24 18:30:00", mapper.readTree(mapper.writeValueAsString(card))
                .get("review_at").asText());
    }

    private CreativeCardSaveDTO input(Long articleId) {
        return new CreativeCardSaveDTO("问题", "实验笔记", "experiment", articleId, null);
    }

    private CreativeCard card() {
        CreativeCard card = new CreativeCard();
        card.setId(91L); card.setUserId(7L); card.setTitle("问题"); card.setStage("experiment");
        return card;
    }
}
