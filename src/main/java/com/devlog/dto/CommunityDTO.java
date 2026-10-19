package com.devlog.dto;

import jakarta.validation.constraints.*;

public final class CommunityDTO {
    private CommunityDTO() {}

    public record CategoryInput(
        @NotBlank @Size(max = 60) String name,
        @NotBlank @Size(max = 80) @Pattern(regexp = "[a-z0-9]+(?:-[a-z0-9]+)*") String slug,
        @Size(max = 300) String description,
        @Min(0) @Max(9999) Integer sort) {}

    public record LinkInput(
        @NotBlank @Size(max = 80) String name,
        @NotBlank @Size(max = 500) String url,
        @Size(max = 500) String avatar,
        @Size(max = 300) String description,
        @Min(0) @Max(9999) Integer sort,
        Boolean visible) {}

    public record MomentInput(
        @NotBlank @Size(max = 5000) String content,
        @Size(max = 500) String imagePath,
        @Size(max = 120) String location,
        Boolean published) {}

    public record CommentInput(
        @NotBlank @Size(min = 2, max = 2000) String content,
        @Positive Long parentId) {}

    public record ModerationInput(
        @NotBlank @Pattern(regexp = "pending|approved|rejected") String status) {}
}
