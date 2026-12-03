package br.com.salgados.domain.service;

import br.com.salgados.domain.model.BackupInfo;

import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Política de retenção dos backups AUTOMÁTICOS (função pura, sem arquivos).
 *
 * <ol>
 *   <li>Diários: mantém o backup mais recente de cada um dos {@code keepDaily} dias mais recentes.</li>
 *   <li>Semanais: dos demais, mantém o mais recente de cada uma das {@code keepWeekly} semanas ISO
 *       mais recentes que ainda não têm nenhum backup diário mantido.</li>
 *   <li>Todo o resto é candidato a apagar.</li>
 * </ol>
 * Quem chama deve passar apenas backups {@code AUTO}: MANUAL e PRE_RESTORE nunca entram aqui.
 */
public final class BackupRetention {

    private BackupRetention() {
    }

    public static List<BackupInfo> toDelete(List<BackupInfo> autos, int keepDaily, int keepWeekly) {
        int daily = Math.max(1, keepDaily);
        int weekly = Math.max(0, keepWeekly);

        List<BackupInfo> sorted = new ArrayList<>(autos);
        sorted.sort(Comparator.comparing(BackupInfo::createdAt).reversed()
                .thenComparing(BackupInfo::fileName, Comparator.reverseOrder()));

        Set<String> keep = new HashSet<>();
        Set<LocalDate> daysKept = new LinkedHashSet<>();
        Set<Integer> weeksCovered = new HashSet<>();

        for (BackupInfo b : sorted) {
            LocalDate day = b.createdAt().toLocalDate();
            if (daysKept.contains(day)) {
                continue; // mais antigo do mesmo dia
            }
            if (daysKept.size() < daily) {
                daysKept.add(day);
                keep.add(b.fileName());
                weeksCovered.add(weekKey(day));
            }
        }

        Set<Integer> weeksKept = new HashSet<>();
        for (BackupInfo b : sorted) {
            if (keep.contains(b.fileName())) {
                continue;
            }
            int week = weekKey(b.createdAt().toLocalDate());
            if (weeksCovered.contains(week) || weeksKept.contains(week)) {
                continue;
            }
            if (weeksKept.size() < weekly) {
                weeksKept.add(week);
                keep.add(b.fileName());
            }
        }

        List<BackupInfo> delete = new ArrayList<>();
        for (BackupInfo b : sorted) {
            if (!keep.contains(b.fileName())) {
                delete.add(b);
            }
        }
        return delete;
    }

    private static int weekKey(LocalDate date) {
        return date.get(IsoFields.WEEK_BASED_YEAR) * 100 + date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
    }
}
