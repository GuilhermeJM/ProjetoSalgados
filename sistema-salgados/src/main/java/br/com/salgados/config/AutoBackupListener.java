package br.com.salgados.config;

import br.com.salgados.domain.service.BackupService;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.stereotype.Component;

/**
 * Backup automático ao encerrar. {@link ContextClosedEvent} é publicado ANTES de os beans (e o pool
 * de conexões) serem destruídos, então o banco ainda está disponível.
 * Fora do perfil de teste para não gerar arquivos nem mexer no banco em memória dos testes.
 */
@Component
@Profile("!test")
public class AutoBackupListener implements ApplicationListener<ContextClosedEvent> {

    private final BackupService backupService;

    public AutoBackupListener(BackupService backupService) {
        this.backupService = backupService;
    }

    @Override
    public void onApplicationEvent(ContextClosedEvent event) {
        backupService.backupOnShutdownIfNeeded(); // nunca lança: falha vira log e não impede o encerramento
    }
}
