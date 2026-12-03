package br.com.salgados.domain.model;

import br.com.salgados.domain.enums.BackupType;

import java.time.LocalDateTime;

/**
 * Um arquivo de backup na pasta de backups. {@code createdAt} vem do nome do arquivo.
 * {@code warning} só é preenchido ao criar (ex.: falha na cópia extra); na listagem é {@code null}.
 */
public record BackupInfo(
        String fileName,
        BackupType type,
        LocalDateTime createdAt,
        long sizeBytes,
        String warning) {

    public BackupInfo withWarning(String newWarning) {
        return new BackupInfo(fileName, type, createdAt, sizeBytes, newWarning);
    }
}
