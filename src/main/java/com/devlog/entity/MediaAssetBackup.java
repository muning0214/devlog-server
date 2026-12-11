package com.devlog.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.time.LocalDateTime;

/** Exact image bytes are stored separately so metadata queries never load the BLOB. */
@Data
@TableName("media_asset_backups")
public class MediaAssetBackup {
    @TableId(type = IdType.INPUT)
    private Long assetId;
    private String sha256;
    private byte[] data;
    private LocalDateTime createdAt;
}
