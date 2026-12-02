package br.com.salgados.domain.enums;

/**
 * Situação de uma produção. No M5 só é gravado {@link #CONFIRMED};
 * {@link #DRAFT} existe no schema para uso futuro (rascunho fora do escopo).
 */
public enum ProductionStatus {
    DRAFT,
    CONFIRMED
}
