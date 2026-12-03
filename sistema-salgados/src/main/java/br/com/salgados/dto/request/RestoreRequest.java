package br.com.salgados.dto.request;

/** Corpo de {@code POST /api/backups/{fileName}/restore}: exige {@code {"confirm": true}}. */
public record RestoreRequest(Boolean confirm) {
}
