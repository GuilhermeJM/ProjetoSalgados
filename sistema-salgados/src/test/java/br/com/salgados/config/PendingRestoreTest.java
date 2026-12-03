package br.com.salgados.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Plano B da restauração: troca do arquivo do banco no próximo início (sem Spring, sem SQLite). */
class PendingRestoreTest {

    private static final String BACKUP = "empresa-manual-20261203-101530.db";

    @TempDir
    Path dataDir;

    @Test
    void semMarcador_naoFazNada() throws IOException {
        Files.writeString(dataDir.resolve("empresa.db"), "atual");

        assertFalse(PendingRestore.isPending(dataDir));
        assertFalse(PendingRestore.applyIfPending(dataDir));
        assertEquals("atual", Files.readString(dataDir.resolve("empresa.db")));
    }

    @Test
    void aplicaATrocaEPreservaOBancoAnterior() throws IOException {
        Path backups = Files.createDirectories(dataDir.resolve("backups"));
        Path backup = backups.resolve(BACKUP);
        Files.writeString(backup, "conteudo-do-backup");
        Files.writeString(dataDir.resolve("empresa.db"), "banco-atual");
        Files.writeString(dataDir.resolve("empresa.db-wal"), "wal");
        Files.writeString(dataDir.resolve("empresa.db-shm"), "shm");

        PendingRestore.register(dataDir, backup);
        assertTrue(PendingRestore.isPending(dataDir));

        assertTrue(PendingRestore.applyIfPending(dataDir));

        assertEquals("conteudo-do-backup", Files.readString(dataDir.resolve("empresa.db")));
        assertEquals("banco-atual", Files.readString(dataDir.resolve(PendingRestore.PREVIOUS_FILE)));
        assertFalse(Files.exists(dataDir.resolve("empresa.db-wal")));
        assertFalse(Files.exists(dataDir.resolve("empresa.db-shm")));
        assertFalse(Files.exists(dataDir.resolve(PendingRestore.MARKER)), "o marcador é consumido");
        assertEquals("conteudo-do-backup", Files.readString(backup), "o backup original não é alterado");
        assertFalse(PendingRestore.applyIfPending(dataDir), "segunda chamada não repete a troca");
    }

    @Test
    void funcionaSemBancoAnterior() throws IOException {
        Path backup = Files.writeString(dataDir.resolve(BACKUP), "novo");
        PendingRestore.register(dataDir, backup);

        assertTrue(PendingRestore.applyIfPending(dataDir));

        assertEquals("novo", Files.readString(dataDir.resolve("empresa.db")));
        assertFalse(Files.exists(dataDir.resolve(PendingRestore.PREVIOUS_FILE)));
    }

    @Test
    void nomeForaDoPadrao_eIgnoradoEBancoAtualFicaIntacto() throws IOException {
        Files.writeString(dataDir.resolve("empresa.db"), "atual");
        Path estranho = Files.writeString(dataDir.resolve("qualquer.db"), "outro");
        PendingRestore.register(dataDir, estranho);

        assertFalse(PendingRestore.applyIfPending(dataDir));

        assertEquals("atual", Files.readString(dataDir.resolve("empresa.db")));
        assertFalse(Files.exists(dataDir.resolve(PendingRestore.MARKER)), "marcador inválido não fica para sempre");
    }

    @Test
    void backupInexistente_eIgnoradoEBancoAtualFicaIntacto() throws IOException {
        Files.writeString(dataDir.resolve("empresa.db"), "atual");
        Files.writeString(dataDir.resolve(PendingRestore.MARKER),
                dataDir.resolve(BACKUP).toString(), StandardCharsets.UTF_8);

        assertFalse(PendingRestore.applyIfPending(dataDir));

        assertEquals("atual", Files.readString(dataDir.resolve("empresa.db")));
    }

    @Test
    void marcadorVazio_eIgnorado() throws IOException {
        Files.writeString(dataDir.resolve("empresa.db"), "atual");
        Files.writeString(dataDir.resolve(PendingRestore.MARKER), "", StandardCharsets.UTF_8);

        assertFalse(PendingRestore.applyIfPending(dataDir));

        assertEquals("atual", Files.readString(dataDir.resolve("empresa.db")));
    }
}
