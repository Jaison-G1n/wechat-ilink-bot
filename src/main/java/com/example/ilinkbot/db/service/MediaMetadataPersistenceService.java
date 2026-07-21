package com.example.ilinkbot.db.service;

import com.example.ilinkbot.db.enums.MediaType;
import com.example.ilinkbot.storage.StoredMedia;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class MediaMetadataPersistenceService {
    private final NamedParameterJdbcTemplate jdbc;

    @Transactional
    public void saveStoredImage(long messageId, StoredMedia media, Instant expiresAt) {
        jdbc.update("""
                INSERT INTO media_metadata (message_id, media_type, storage_path, mime_type, format, file_extension, size_bytes, checksum_sha256, width, height, status, expires_at)
                VALUES (:messageId, :mediaType, :storagePath, :mimeType, :format, :extension, :sizeBytes, :sha256, :width, :height, 'STORED', :expiresAt)
                """, new MapSqlParameterSource()
                .addValue("messageId", messageId).addValue("mediaType", MediaType.IMAGE.name())
                .addValue("storagePath", media.relativeStoragePath()).addValue("mimeType", media.mimeType())
                .addValue("format", media.extension()).addValue("extension", media.extension())
                .addValue("sizeBytes", media.sizeBytes()).addValue("sha256", media.sha256())
                .addValue("width", media.width()).addValue("height", media.height())
                .addValue("expiresAt", expiresAt == null ? null : expiresAt.toString()));
    }
}
