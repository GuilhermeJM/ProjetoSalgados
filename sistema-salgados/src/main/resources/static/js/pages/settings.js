// Tela Configurações (M6a) — #/configuracoes: margem-alvo, política de backup e backups.
// O frontend só coleta e exibe: validação e regras ficam no servidor.
import { api, ApiError } from '../api.js';
import { esc, toast, parseDecimal, confirmDialog } from '../ui.js';
import { formatDateTime } from '../format.js';

const BASE = '/api';

// ---- normalização (único ponto a mexer se o DTO mudar)
const normSettings = (s) => ({
  margin: Number(s.targetMarginPercent),
  autoOnExit: !!s.backupAutoOnExit,
  keepDaily: Number(s.backupKeepDaily),
  keepWeekly: Number(s.backupKeepWeekly),
  extraDir: s.backupExtraDir || '',
  backupDir: s.backupDir || '',
});
const normBackup = (b) => ({
  fileName: b.fileName,
  type: b.type,
  createdAt: b.createdAt,
  sizeBytes: Number(b.sizeBytes),
  warning: b.warning || null,
});

const TYPE_LABEL = {
  MANUAL: ['Manual', 'badge-info'],
  AUTO: ['Automático', 'badge-off'],
  PRE_RESTORE: ['Segurança (antes de restaurar)', 'badge-warn'],
};

function msgOf(e) {
  if (e instanceof ApiError) return (e.body && e.body.message) || e.message || 'Erro ao falar com o servidor.';
  return 'Não foi possível concluir a operação. Tente novamente.';
}

function fmtSize(bytes) {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toLocaleString('pt-BR', { maximumFractionDigits: 1 })} KB`;
  return `${(bytes / (1024 * 1024)).toLocaleString('pt-BR', { maximumFractionDigits: 1 })} MB`;
}

const fieldNumber = (n) => Number(n).toLocaleString('pt-BR', { useGrouping: false, maximumFractionDigits: 2 });

export async function render(container) {
  container.innerHTML = `
    <div class="page-header">
      <div>
        <h1>Configurações</h1>
        <p class="subtitle">Margem de preço e proteção dos seus dados (backup e restauração).</p>
      </div>
    </div>

    <div class="card settings-card">
      <div class="section-title">Preço</div>
      <div class="settings-grid">
        <div class="field">
          <label for="st-margin">Margem-alvo padrão (%)</label>
          <input id="st-margin" inputmode="decimal" autocomplete="off">
          <div class="field-error" id="e-targetMarginPercent"></div>
          <div class="hint">Usada na simulação quando você não informa outra margem. Vale para preços novos; produções já confirmadas não mudam.</div>
        </div>
      </div>

      <div class="section-title">Backup</div>
      <div class="settings-grid">
        <div class="field">
          <label class="check-row"><input type="checkbox" id="st-auto"> Fazer backup automático ao encerrar o sistema</label>
          <div class="field-error" id="e-backupAutoOnExit"></div>
          <div class="hint">No máximo um por dia. Só acontece quando o sistema é encerrado normalmente.</div>
        </div>
        <div class="field">
          <label for="st-daily">Backups diários a manter</label>
          <input id="st-daily" inputmode="numeric" autocomplete="off">
          <div class="field-error" id="e-backupKeepDaily"></div>
        </div>
        <div class="field">
          <label for="st-weekly">Backups semanais a manter</label>
          <input id="st-weekly" inputmode="numeric" autocomplete="off">
          <div class="field-error" id="e-backupKeepWeekly"></div>
          <div class="hint">Só os backups automáticos são apagados. Os manuais e os de segurança nunca são apagados pelo sistema.</div>
        </div>
        <div class="field settings-wide">
          <label for="st-extra">Pasta de cópia extra (opcional)</label>
          <input id="st-extra" autocomplete="off" placeholder="Ex.: /run/media/usuario/PENDRIVE/backups">
          <div class="field-error" id="e-backupExtraDir"></div>
          <div class="hint">Cada backup também é copiado para esta pasta. Use um pendrive ou outro disco: o backup padrão fica no mesmo disco do sistema e não protege contra falha do disco.</div>
        </div>
      </div>
      <div class="form-error" id="st-error"></div>
      <div class="actions"><button class="btn btn-primary" id="st-save" disabled>Salvar configurações</button></div>
    </div>

    <div class="card settings-card">
      <div class="page-header" style="margin-bottom:8px">
        <div>
          <div class="section-title" style="margin:0">Backups</div>
          <p class="hint" id="bk-dir"></p>
        </div>
        <button class="btn btn-primary" id="bk-create">Fazer backup agora</button>
      </div>
      <div id="bk-body"><div class="state">Carregando…</div></div>
      <p class="hint">Para restaurar um arquivo que está fora desta pasta (por exemplo, de um pendrive), copie-o para a pasta de backups e
        renomeie para <strong>empresa-manual-AAAAMMDD-HHMMSS.db</strong>. Ele aparecerá na lista acima.</p>
    </div>`;

  const $ = (sel) => container.querySelector(sel);
  const state = { settings: null, backups: [] };

  function clearErrors() {
    $('#st-error').textContent = '';
    container.querySelectorAll('[id^="e-"]').forEach((el) => { el.textContent = ''; });
  }

  function fillSettings(s) {
    state.settings = s;
    $('#st-margin').value = fieldNumber(s.margin);
    $('#st-auto').checked = s.autoOnExit;
    $('#st-daily').value = String(s.keepDaily);
    $('#st-weekly').value = String(s.keepWeekly);
    $('#st-extra').value = s.extraDir;
    $('#bk-dir').textContent = s.backupDir ? `Pasta dos backups: ${s.backupDir}` : '';
    $('#st-save').disabled = false;
  }

  function drawBackups() {
    const body = $('#bk-body');
    if (!state.backups.length) {
      body.innerHTML = '<div class="state">Nenhum backup ainda. Clique em "Fazer backup agora" para criar o primeiro.</div>';
      return;
    }
    body.innerHTML = `
      <table>
        <thead><tr><th>Data</th><th>Tipo</th><th>Arquivo</th><th class="num">Tamanho</th><th></th></tr></thead>
        <tbody>
          ${state.backups.map((b) => {
            const [label, cls] = TYPE_LABEL[b.type] || [b.type, 'badge-off'];
            return `
              <tr>
                <td>${esc(formatDateTime(b.createdAt))}</td>
                <td><span class="badge ${cls}">${esc(label)}</span></td>
                <td>${esc(b.fileName)}</td>
                <td class="num">${esc(fmtSize(b.sizeBytes))}</td>
                <td class="actions">
                  <button class="btn btn-sm" data-act="validate" data-name="${esc(b.fileName)}">Validar</button>
                  <button class="btn btn-sm btn-danger" data-act="restore" data-name="${esc(b.fileName)}">Restaurar</button>
                </td>
              </tr>`;
          }).join('')}
        </tbody>
      </table>`;
  }

  async function loadBackups() {
    try {
      state.backups = (await api('GET', `${BASE}/backups`)).map(normBackup);
      drawBackups();
    } catch (e) {
      $('#bk-body').innerHTML = `<div class="state state-error">${esc(msgOf(e))}</div>`;
    }
  }

  async function loadSettings() {
    try {
      fillSettings(normSettings(await api('GET', `${BASE}/settings`)));
    } catch (e) {
      $('#st-error').textContent = msgOf(e);
    }
  }

  // ---------- salvar configurações
  async function save() {
    clearErrors();
    const margin = parseDecimal($('#st-margin').value);
    const daily = parseDecimal($('#st-daily').value);
    const weekly = parseDecimal($('#st-weekly').value);
    let invalid = false;
    if (margin == null || Number.isNaN(margin)) { $('#e-targetMarginPercent').textContent = 'Informe a margem em %.'; invalid = true; }
    if (daily == null || !Number.isInteger(daily)) { $('#e-backupKeepDaily').textContent = 'Informe um número inteiro.'; invalid = true; }
    if (weekly == null || !Number.isInteger(weekly)) { $('#e-backupKeepWeekly').textContent = 'Informe um número inteiro.'; invalid = true; }
    if (invalid) return;

    const btn = $('#st-save');
    btn.disabled = true;
    try {
      const saved = await api('PUT', `${BASE}/settings`, {
        targetMarginPercent: margin,
        backupAutoOnExit: $('#st-auto').checked,
        backupKeepDaily: daily,
        backupKeepWeekly: weekly,
        backupExtraDir: $('#st-extra').value.trim() || null,
      });
      fillSettings(normSettings(saved));
      toast('Configurações salvas.', 'success');
    } catch (e) {
      $('#st-error').textContent = msgOf(e);
      const fe = (e instanceof ApiError && e.body && e.body.fieldErrors) || {};
      for (const [field, message] of Object.entries(fe)) {
        const target = container.querySelector(`#e-${field}`);
        if (target) target.textContent = message;
      }
    } finally {
      btn.disabled = false;
    }
  }

  // ---------- backups
  async function createBackup() {
    const btn = $('#bk-create');
    btn.disabled = true;
    btn.textContent = 'Criando backup…';
    try {
      const created = normBackup(await api('POST', `${BASE}/backups`));
      toast(`Backup criado e verificado: ${created.fileName}`, 'success');
      if (created.warning) toast(created.warning, 'error');
      await loadBackups();
    } catch (e) {
      toast(msgOf(e), 'error');
    } finally {
      btn.disabled = false;
      btn.textContent = 'Fazer backup agora';
    }
  }

  async function validateBackup(name) {
    try {
      const v = await api('POST', `${BASE}/backups/${encodeURIComponent(name)}/validate`);
      if (v.valid) toast(`${name}: backup íntegro e completo.`, 'success');
      else toast(`${name}: ${v.message}`, 'error');
    } catch (e) {
      toast(msgOf(e), 'error');
    }
  }

  async function restoreBackup(name) {
    const item = state.backups.find((b) => b.fileName === name);
    const when = item ? formatDateTime(item.createdAt) : name;
    const ok = await confirmDialog({
      title: 'Restaurar este backup?',
      message:
        `Os dados atuais do sistema serão SUBSTITUÍDOS pelos do backup de ${when}. ` +
        'Tudo o que foi registrado depois dele (compras, produções, ajustes) será perdido, ' +
        'mas antes disso o sistema guarda automaticamente um backup de segurança do estado atual, ' +
        'que também poderá ser restaurado.',
      confirmLabel: 'Restaurar',
      danger: true,
    });
    if (!ok) return;
    try {
      const r = await api('POST', `${BASE}/backups/${encodeURIComponent(name)}/restore`, { confirm: true });
      const aviso = r.reconciliationDivergences > 0
        ? ` Atenção: ${r.reconciliationDivergences} ingrediente(s) com saldo diferente do extrato; use "Conferir estoque" na tela Estoque.`
        : ' O estoque confere com o extrato.';
      await confirmDialog({
        title: r.integrityOk ? 'Restauração concluída' : 'Restauração concluída com alerta',
        message:
          (r.integrityOk ? 'O banco foi restaurado e está íntegro.' : 'O banco foi restaurado, mas a verificação de integridade indicou problema.') +
          aviso + ` Backup de segurança do estado anterior: ${r.preRestoreBackup}. A página será recarregada.`,
        confirmLabel: 'Recarregar',
      });
      location.reload();
    } catch (e) {
      toast(msgOf(e), 'error');
    }
  }

  // ---------- eventos
  $('#st-save').onclick = save;
  $('#bk-create').onclick = createBackup;
  $('#bk-body').addEventListener('click', (ev) => {
    const btn = ev.target.closest('button[data-act]');
    if (!btn) return;
    if (btn.dataset.act === 'validate') validateBackup(btn.dataset.name);
    else if (btn.dataset.act === 'restore') restoreBackup(btn.dataset.name);
  });

  await Promise.all([loadSettings(), loadBackups()]);
}
