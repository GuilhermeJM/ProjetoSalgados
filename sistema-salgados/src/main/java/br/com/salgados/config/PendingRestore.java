package br.com.salgados.config;

import br.com.salgados.domain.service.BackupNaming;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * Plano B da restauração (decisão 2 do M6a): se a restauração "em linha" falhar, o backup escolhido
 * é registrado aqui e a troca do arquivo do banco acontece no PRÓXIMO início, antes de o pool abrir.
 *
 * Sem dependência de Spring: roda em {@code main()}, antes de {@code SpringApplication.run}.
 */
public final class PendingRestore {

    public static final String MARKER = "pending-restore.txt";
    public static final String DATABASE_FILE = "empresa.db";
    public static final String PREVIOUS_FILE = "empresa.db.before-restore";

    private PendingRestore() {
    }

    /** Pasta de dados antes de o Spring subir: -Dapp.data-dir, variável APP_DATA_DIR ou o padrão. */
    public static Path defaultDataDir() {
        String fromProperty = System.getProperty("app.data-dir");
        if (fromProperty != null && !fromProperty.isBlank()) {
            return Path.of(fromProperty);
        }
        String fromEnv = System.getenv("APP_DATA_DIR");
        if (fromEnv != null && !fromEnv.isBlank()) {
            return Path.of(fromEnv);
        }
        return Path.of(System.getProperty("user.home"), "SistemaSalgados", "data");
    }

    /** Registra a restauração pendente (grava o caminho absoluto do backup). */
    public static void register(Path dataDir, Path backupFile) throws IOException {
        Files.createDirectories(dataDir);
        Files.writeString(dataDir.resolve(MARKER), backupFile.toAbsolutePath().toString(), StandardCharsets.UTF_8);
    }

    public static boolean isPending(Path dataDir) {
        return Files.isRegularFile(dataDir.resolve(MARKER));
    }

    /**
     * Aplica a restauração pendente, se houver. O banco anterior é preservado em
     * {@code empresa.db.before-restore}. Nunca lança: em caso de erro o banco atual fica como estava.
     *
     * @return true se a troca foi feita
     */
    public static boolean applyIfPending(Path dataDir) {
        Path marker = dataDir.resolve(MARKER);
        if (!Files.isRegularFile(marker)) {
            return false;
        }
        try {
            List<String> lines = Files.readAllLines(marker, StandardCharsets.UTF_8);
            Path backup = lines.isEmpty() ? null : Path.of(lines.get(0).trim());
            Files.deleteIfExists(marker); // sempre consome o marcador: evita repetir a tentativa a cada start

            if (backup == null || backup.getFileName() == null
                    || BackupNaming.parse(backup.getFileName().toString()).isEmpty()
                    || !Files.isRegularFile(backup)) {
                System.err.println("[restauração pendente] ignorada: backup inválido ou inexistente (" + backup + ").");
                return false;
            }

            Path db = dataDir.resolve(DATABASE_FILE);
            Path temp = dataDir.resolve(DATABASE_FILE + ".restoring");
            Files.copy(backup, temp, StandardCopyOption.REPLACE_EXISTING);

            if (Files.exists(db)) {
                Files.move(db, dataDir.resolve(PREVIOUS_FILE), StandardCopyOption.REPLACE_EXISTING);
            }
            for (String suffix : List.of("-wal", "-shm", "-journal")) {
                Files.deleteIfExists(dataDir.resolve(DATABASE_FILE + suffix));
            }
            Files.move(temp, db, StandardCopyOption.REPLACE_EXISTING);
            System.err.println("[restauração pendente] banco restaurado a partir de " + backup.getFileName()
                    + ". O banco anterior ficou em " + PREVIOUS_FILE + ".");
            return true;
        } catch (IOException | RuntimeException e) {
            System.err.println("[restauração pendente] falhou, o banco atual foi mantido: " + e);
            return false;
        }
    }
}
