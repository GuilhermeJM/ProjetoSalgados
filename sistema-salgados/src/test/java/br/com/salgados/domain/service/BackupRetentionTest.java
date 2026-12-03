package br.com.salgados.domain.service;

import br.com.salgados.domain.enums.BackupType;
import br.com.salgados.domain.model.BackupInfo;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Retenção dos backups automáticos (função pura). Datas simuladas a partir de uma "hoje" fixa:
 * quarta-feira 02/12/2026 (semana ISO 49: 30/11 a 06/12).
 */
class BackupRetentionTest {

    private static final LocalDate HOJE = LocalDate.of(2026, 12, 2);

    @Test
    void padrao7Diarios4Semanais_mantemOEsperado() {
        // um backup automático por dia, de 02/12 até 01/11 (32 dias)
        List<BackupInfo> autos = umPorDia(HOJE, 32);

        List<BackupInfo> apagar = BackupRetention.toDelete(autos, 7, 4);
        Set<String> mantidos = autos.stream().map(BackupInfo::fileName).collect(Collectors.toSet());
        apagar.forEach(b -> mantidos.remove(b.fileName()));

        // 7 diários: 02/12 .. 26/11 (semanas 49 e 48)
        // 4 semanais (o mais recente de cada semana ainda sem diário): 22/11 (s47), 15/11 (s46), 08/11 (s45), 01/11 (s44)
        Set<String> esperados = Set.of(
                nome(HOJE), nome(HOJE.minusDays(1)), nome(HOJE.minusDays(2)), nome(HOJE.minusDays(3)),
                nome(HOJE.minusDays(4)), nome(HOJE.minusDays(5)), nome(HOJE.minusDays(6)),
                nome(LocalDate.of(2026, 11, 22)), nome(LocalDate.of(2026, 11, 15)),
                nome(LocalDate.of(2026, 11, 8)), nome(LocalDate.of(2026, 11, 1)));
        assertEquals(esperados, mantidos);
        assertEquals(32 - 11, apagar.size());
    }

    @Test
    void menosBackupsQueOLimite_naoApagaNada() {
        List<BackupInfo> autos = umPorDia(HOJE, 5);

        assertTrue(BackupRetention.toDelete(autos, 7, 4).isEmpty());
    }

    @Test
    void listaVazia_naoApagaNada() {
        assertTrue(BackupRetention.toDelete(List.of(), 7, 4).isEmpty());
    }

    @Test
    void umDiarioESemSemanais_mantemSoOMaisRecente() {
        List<BackupInfo> autos = umPorDia(HOJE, 10);

        List<BackupInfo> apagar = BackupRetention.toDelete(autos, 1, 0);

        assertEquals(9, apagar.size());
        assertTrue(apagar.stream().noneMatch(b -> b.fileName().equals(nome(HOJE))));
    }

    @Test
    void doisNoMesmoDia_mantemSoOMaisRecenteDoDia() {
        BackupInfo manha = auto(HOJE, LocalTime.of(8, 0, 0));
        BackupInfo noite = auto(HOJE, LocalTime.of(22, 0, 0));
        BackupInfo ontem = auto(HOJE.minusDays(1), LocalTime.of(22, 0, 0));

        List<BackupInfo> apagar = BackupRetention.toDelete(List.of(manha, noite, ontem), 7, 0);

        assertEquals(List.of(manha.fileName()), apagar.stream().map(BackupInfo::fileName).toList());
    }

    @Test
    void semanaJaCobertaPorDiario_naoGeraSemanalExtra() {
        // diários cobrem 02/12 (s49) e 29/11 (s48); 28/11 também é s48 => descartado mesmo havendo semanais livres
        BackupInfo d1 = auto(HOJE, LocalTime.NOON);
        BackupInfo d2 = auto(LocalDate.of(2026, 11, 29), LocalTime.NOON);
        BackupInfo mesmaSemana = auto(LocalDate.of(2026, 11, 28), LocalTime.NOON);

        List<BackupInfo> apagar = BackupRetention.toDelete(List.of(d1, d2, mesmaSemana), 2, 4);

        assertEquals(List.of(mesmaSemana.fileName()), apagar.stream().map(BackupInfo::fileName).toList());
    }

    @Test
    void limitesInvalidosViramMinimoSeguro() {
        List<BackupInfo> autos = umPorDia(HOJE, 3);

        // diário < 1 vira 1 (nunca apaga tudo); semanal negativo vira 0
        List<BackupInfo> apagar = BackupRetention.toDelete(autos, 0, -5);

        assertEquals(2, apagar.size());
        assertTrue(apagar.stream().noneMatch(b -> b.fileName().equals(nome(HOJE))));
    }

    // ---- helpers

    private static List<BackupInfo> umPorDia(LocalDate ultimo, int dias) {
        List<BackupInfo> lista = new ArrayList<>();
        for (int i = 0; i < dias; i++) {
            lista.add(auto(ultimo.minusDays(i), LocalTime.of(23, 30, 0)));
        }
        return lista;
    }

    private static String nome(LocalDate dia) {
        return auto(dia, LocalTime.of(23, 30, 0)).fileName();
    }

    private static BackupInfo auto(LocalDate dia, LocalTime hora) {
        LocalDateTime at = LocalDateTime.of(dia, hora);
        return new BackupInfo(BackupNaming.fileName(BackupType.AUTO, at), BackupType.AUTO, at, 1024, null);
    }
}
