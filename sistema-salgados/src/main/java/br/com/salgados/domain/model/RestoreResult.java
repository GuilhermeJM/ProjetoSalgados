package br.com.salgados.domain.model;

/**
 * Resultado de uma restauração concluída. {@code reconciliationDivergences} = ingredientes cujo
 * saldo/custo guardado difere do recalculado a partir do extrato (esperado: 0).
 */
public record RestoreResult(
        String restoredFrom,
        String preRestoreBackup,
        boolean integrityOk,
        int reconciliationDivergences) {
}
