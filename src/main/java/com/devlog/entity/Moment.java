package com.devlog.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("moments")
public class Moment {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String content;
    private String imagePath;
    private String location;
    private Boolean published;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
