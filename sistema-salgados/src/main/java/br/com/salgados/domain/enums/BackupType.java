package br.com.salgados.domain.enums;

import java.util.Optional;

/** Tipo de backup; o prefixo faz parte do nome do arquivo. */
public enum BackupType {
    MANUAL("manual"),
    AUTO("auto"),
    PRE_RESTORE("pre-restore");

    private final String prefix;

    BackupType(String prefix) {
        this.prefix = prefix;
    }

    public String prefix() {
        return prefix;
    }

    public static Optional<BackupType> fromPrefix(String prefix) {
        for (BackupType type : values()) {
            if (type.prefix.equals(prefix)) {
                return Optional.of(type);
            }
        }
        return Optional.empty();
    }
}
