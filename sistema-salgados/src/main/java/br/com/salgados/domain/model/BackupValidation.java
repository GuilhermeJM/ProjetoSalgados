package br.com.salgados.domain.model;

import java.util.List;

/** Resultado da validação de um arquivo de backup (não altera nada). */
public record BackupValidation(
        String fileName,
        boolean valid,
        boolean integrityOk,
        List<String> missingTables,
        String message) {
}
