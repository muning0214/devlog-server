package com.devlog.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("media_assets")
public class MediaAsset {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String path;
    private String originalName;
    private String mime;
    private Long sizeBytes;
    private LocalDateTime createdAt;
}
