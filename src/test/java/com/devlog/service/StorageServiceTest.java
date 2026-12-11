package com.devlog.service;

import com.devlog.common.jwt.CurrentUser;
import com.devlog.config.DevLogProperties;
import com.devlog.entity.MediaAsset;
import com.devlog.mapper.MediaAssetMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StorageServiceTest {
    @TempDir Path uploads;
    @Mock MediaAssetMapper mapper;
    @Mock JdbcTemplate jdbc;
    @Mock PlatformTransactionManager transactions;
    StorageService storage;

    @BeforeEach void setup() throws Exception {
        var properties = new DevLogProperties(null,
                new DevLogProperties.Upload(uploads.toString(), "/uploads", null, null),
                null, null, null);
        storage = new StorageService(properties, mapper, jdbc, transactions);
        CurrentUser.set(new CurrentUser.Principal(7L, "test@devlog.local", "Test", "AUTHOR"));
        when(mapper.insert(any(MediaAsset.class))).thenAnswer(invocation -> {
            invocation.<MediaAsset>getArgument(0).setId(12L);
            return 1;
        });
    }

    @AfterEach void clearUser() { CurrentUser.clear(); }

    private SimpleTransactionStatus imageTransaction() {
        var status = new SimpleTransactionStatus();
        when(transactions.getTransaction(any())).thenReturn(status);
        return status;
    }

    private long diskFiles() throws Exception {
        try (var files = Files.walk(uploads)) { return files.filter(Files::isRegularFile).count(); }
    }

    @Test void imageKeepsExactBytesAndHashInOneCommittedTransaction() throws Exception {
        var status = imageTransaction();
        byte[] bytes = new byte[] { (byte) 0x89, 'P', 'N', 'G', 0, 13, 10, (byte) 0xff };
        var saved = storage.store(new MockMultipartFile("file", "original.png", "image/png", bytes), "images");

        assertArrayEquals(bytes, Files.readAllBytes(uploads.resolve(saved.path())));
        String expectedHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        verify(jdbc).update(startsWith("INSERT INTO media_asset_backups"), eq(12L), eq(expectedHash), aryEq(bytes));
        verify(transactions).commit(status);
        verify(transactions, never()).rollback(any());
        assertEquals(1, diskFiles());
    }

    @Test void failedBackupRollsBackMetadataAndRemovesNewDiskFile() throws Exception {
        var status = imageTransaction();
        when(jdbc.update(anyString(), anyLong(), anyString(), any(byte[].class)))
                .thenThrow(new DataIntegrityViolationException("backup rejected"));

        assertThrows(DataIntegrityViolationException.class,
                () -> storage.store(new MockMultipartFile("file", "failed.png", "image/png", new byte[] { 1, 2, 3 }), "images"));
        verify(transactions).rollback(status);
        verify(transactions, never()).commit(any());
        assertEquals(0, diskFiles());
    }

    @Test void failedCommitAlsoRemovesNewDiskFile() throws Exception {
        var status = imageTransaction();
        doThrow(new DataAccessResourceFailureException("commit rejected")).when(transactions).commit(status);

        assertThrows(DataAccessResourceFailureException.class,
                () -> storage.store(new MockMultipartFile("file", "failed.png", "image/png", new byte[] { 1, 2, 3 }), "covers"));
        assertEquals(0, diskFiles());
    }

    @Test void attachmentStillUsesDiskAndMetadataWithoutImageBackup() throws Exception {
        byte[] bytes = new byte[] { 1, 2, 3 };
        var saved = storage.store(new MockMultipartFile("file", "notes.pdf", "application/pdf", bytes), "attachments");

        assertArrayEquals(bytes, Files.readAllBytes(uploads.resolve(saved.path())));
        verifyNoInteractions(jdbc, transactions);
        assertEquals(1, diskFiles());
    }
}
