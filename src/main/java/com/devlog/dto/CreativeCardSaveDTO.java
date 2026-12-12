package com.devlog.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

/** Full replacement of an author's private creative card; ownership never comes from input. */
public record CreativeCardSaveDTO(
        @NotBlank(message = "请先写下一个想法")
        @Size(max = 160, message = "卡片标题不能超过 160 字")
        String title,

        @Size(max = 4000, message = "卡片笔记不能超过 4000 字")
        String note,

        @NotBlank(message = "请选择创作阶段")
        @Pattern(regexp = "question|experiment|writing|revisit", message = "创作阶段不正确")
        String stage,

        @Positive(message = "关联文章不正确")
        Long articleId,

        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        LocalDateTime reviewAt) {
}
