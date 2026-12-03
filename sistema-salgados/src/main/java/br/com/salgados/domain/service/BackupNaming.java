package br.com.salgados.domain.service;

import br.com.salgados.domain.enums.BackupType;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Regra única do nome de arquivo de backup: {@code empresa-{manual|auto|pre-restore}-yyyyMMdd-HHmmss.db}.
 * É também a proteção contra path traversal: nenhum nome fora deste padrão é aceito.
 */
public final class BackupNaming {

    public static final Pattern PATTERN =
            Pattern.compile("^empresa-(manual|auto|pre-restore)-(\\d{8}-\\d{6})\\.db$");

    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("uuuuMMdd-HHmmss").withResolverStyle(ResolverStyle.STRICT);

    /** Tipo e data extraídos de um nome válido. */
    public record Parsed(BackupType type, LocalDateTime createdAt) {
    }

    private BackupNaming() {
    }

    public static String fileName(BackupType type, LocalDateTime at) {
        return "empresa-" + type.prefix() + "-" + STAMP.format(at) + ".db";
    }

    /** Vazio se o nome não segue o padrão ou tem data/hora impossível. */
    public static Optional<Parsed> parse(String fileName) {
        if (fileName == null) {
            return Optional.empty();
        }
        Matcher m = PATTERN.matcher(fileName);
        if (!m.matches()) {
            return Optional.empty();
        }
        try {
            LocalDateTime at = LocalDateTime.parse(m.group(2), STAMP);
            return BackupType.fromPrefix(m.group(1)).map(type -> new Parsed(type, at));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }
}
