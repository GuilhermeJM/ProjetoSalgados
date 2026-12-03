package br.com.salgados.domain.service;

import br.com.salgados.domain.enums.BackupType;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Padrão de nome do backup = proteção contra path traversal (puro, sem Spring). */
class BackupNamingTest {

    @Test
    void montaENomeDosTresTipos() {
        LocalDateTime at = LocalDateTime.of(2026, 12, 3, 10, 15, 30);

        assertEquals("empresa-manual-20261203-101530.db", BackupNaming.fileName(BackupType.MANUAL, at));
        assertEquals("empresa-auto-20261203-101530.db", BackupNaming.fileName(BackupType.AUTO, at));
        assertEquals("empresa-pre-restore-20261203-101530.db", BackupNaming.fileName(BackupType.PRE_RESTORE, at));
    }

    @Test
    void lerONomeDevolveTipoEData() {
        var parsed = BackupNaming.parse("empresa-pre-restore-20261203-235959.db").orElseThrow();

        assertEquals(BackupType.PRE_RESTORE, parsed.type());
        assertEquals(LocalDateTime.of(2026, 12, 3, 23, 59, 59), parsed.createdAt());
    }

    @Test
    void nomeGeradoSempreVoltaIgualAoLer() {
        LocalDateTime at = LocalDateTime.of(2027, 1, 9, 0, 0, 5);
        for (BackupType type : BackupType.values()) {
            var parsed = BackupNaming.parse(BackupNaming.fileName(type, at)).orElseThrow();
            assertEquals(type, parsed.type());
            assertEquals(at, parsed.createdAt());
        }
    }

    @Test
    void recusaNomesForaDoPadrao() {
        List<String> invalidos = List.of(
                "../empresa-manual-20261203-101530.db",
                "../../etc/passwd",
                "/etc/passwd",
                "empresa-manual-20261203-101530.db/../x.db",
                "sub/empresa-manual-20261203-101530.db",
                "empresa-manual-20261203-101530.db.bak",
                "empresa-manual-20261203-101530.DB",
                "empresa-outro-20261203-101530.db",
                "empresa-manual-2026-12-03.db",
                "empresa-manual-20261203.db",
                "backup.db",
                " empresa-manual-20261203-101530.db",
                "",
                "empresa-manual-20261203-101530.db\n");
        for (String nome : invalidos) {
            assertTrue(BackupNaming.parse(nome).isEmpty(), "deveria recusar: [" + nome + "]");
        }
        assertTrue(BackupNaming.parse(null).isEmpty());
    }

    @Test
    void recusaDataEHoraImpossiveis() {
        assertTrue(BackupNaming.parse("empresa-manual-20261302-101530.db").isEmpty(), "mês 13");
        assertTrue(BackupNaming.parse("empresa-manual-20260230-101530.db").isEmpty(), "30 de fevereiro");
        assertTrue(BackupNaming.parse("empresa-manual-20261203-250000.db").isEmpty(), "hora 25");
        assertTrue(BackupNaming.parse("empresa-manual-20261203-106000.db").isEmpty(), "minuto 60");
    }
}
