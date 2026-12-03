package br.com.salgados.controller;

import br.com.salgados.domain.enums.BackupType;
import br.com.salgados.domain.model.BackupInfo;
import br.com.salgados.domain.model.BackupValidation;
import br.com.salgados.domain.model.RestoreResult;
import br.com.salgados.domain.service.BackupService;
import br.com.salgados.dto.request.RestoreRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Só HTTP. Nenhuma rota recebe caminho de arquivo: apenas o NOME do backup (validado no service). */
@RestController
@RequestMapping("/api/backups")
public class BackupController {

    private final BackupService backupService;

    public BackupController(BackupService backupService) {
        this.backupService = backupService;
    }

    @GetMapping
    public List<BackupInfo> list() {
        return backupService.list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public BackupInfo create() {
        return backupService.create(BackupType.MANUAL);
    }

    @PostMapping("/{fileName}/validate")
    public BackupValidation validate(@PathVariable("fileName") String fileName) {
        return backupService.validate(fileName);
    }

    @PostMapping("/{fileName}/restore")
    public RestoreResult restore(@PathVariable("fileName") String fileName,
                                 @RequestBody(required = false) RestoreRequest body) {
        boolean confirmed = body != null && Boolean.TRUE.equals(body.confirm());
        return backupService.restore(fileName, confirmed);
    }
}
