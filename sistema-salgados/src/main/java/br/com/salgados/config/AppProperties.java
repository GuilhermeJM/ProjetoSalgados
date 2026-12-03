package br.com.salgados.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.nio.file.Path;

/**
 * Caminhos configuráveis (prefixo {@code app.*}).
 * <ul>
 *   <li>{@code app.data-dir}: pasta do banco (padrão {@code ${user.home}/SistemaSalgados/data}).</li>
 *   <li>{@code app.backup-dir}: pasta dos backups (padrão {@code <data-dir>/backups}).</li>
 * </ul>
 */
@Component
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private Path dataDir = Path.of(System.getProperty("user.home"), "SistemaSalgados", "data");
    private Path backupDir;

    public Path getDataDir() {
        return dataDir;
    }

    public void setDataDir(Path dataDir) {
        this.dataDir = dataDir;
    }

    public Path getBackupDir() {
        return backupDir != null ? backupDir : dataDir.resolve("backups");
    }

    public void setBackupDir(Path backupDir) {
        this.backupDir = backupDir;
    }

    /** Arquivo do banco ativo. */
    public Path databaseFile() {
        return dataDir.resolve(PendingRestore.DATABASE_FILE);
    }
}
