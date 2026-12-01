// Tela Estoque (M3 frontend) — #/estoque (saldo) e #/estoque/extrato | #/estoque/{ingredientId}/extrato
// O frontend só exibe e formata. Nenhuma regra de saldo/custo é calculada aqui.
import { api, ApiError } from '../api.js';
import { esc, debounce, toast, parseDecimal, openFormDialog, confirmDialog } from '../ui.js';
import { formatQuantity, formatCurrency, formatCostPerUnit, formatDateTime } from '../format.js';

const MOVEMENT_LIMIT = 500;
const UNIT_OPTIONS = { G: ['G', 'KG'], ML: ['ML', 'L'], UN: ['UN'] };
const UNIT_TEXT = { G: 'g', KG: 'kg', ML: 'mL', L: 'L', UN: 'un' };
const TYPES = {
  PURCHASE: { label: 'Compra', cls: 'badge-info' },
  PRODUCTION: { label: 'Produção', cls: 'badge-off' },
  ADJUSTMENT: { label: 'Ajuste', cls: 'badge-warn' },
  LOSS: { label: 'Perda', cls: 'badge-bad' },
  REVERSAL: { label: 'Estorno', cls: 'badge-off' },
};

// ---------- normalização das respostas (ajustar aqui se algum nome de campo divergir) ----------
function normBalance(r) {
  return {
    id: r.ingredientId ?? r.id,
    name: r.name ?? r.ingredientName ?? r.ingredient ?? '',
    category: r.category || '',
    baseUnit: r.baseUnit,
    stock: Number(r.currentStock ?? r.stock ?? r.quantity ?? 0),
    min: Number(r.minimumStock ?? r.minimum ?? 0),
    avg: Number(r.currentAverageCost ?? r.averageCost ?? 0),
    value: Number(r.stockValue ?? 0),
    below: !!r.belowMinimum,
    active: r.active !== false,
  };
}
function normMovement(m) {
  return {
    id: m.id,
    ingredientId: m.ingredientId,
    name: m.ingredientName ?? m.ingredient ?? '',
    baseUnit: m.baseUnit,
    type: m.movementType ?? m.type,
    qty: Number(m.quantity),
    sourceType: m.sourceType,
    sourceId: m.sourceId,
    at: m.occurredAt,
    reason: m.reason || '',
  };
}
function normIngredient(i) {
  return { id: i.id, name: i.name, baseUnit: i.baseUnit, active: i.active !== false };
}
function normRecon(r) {
  const entries = (r.entries ?? r.divergences ?? r.discrepancies ?? []).map((e) => ({
    name: e.ingredientName ?? e.name ?? `#${e.ingredientId}`,
    baseUnit: e.baseUnit,
    storedStock: e.storedStock ?? e.currentStock ?? e.savedStock,
    expectedStock: e.expectedStock ?? e.calculatedStock,
    storedCost: e.storedAverageCost ?? e.currentAverageCost ?? e.savedAverageCost,
    expectedCost: e.expectedAverageCost ?? e.calculatedAverageCost,
  }));
  return { checked: r.checked ?? r.checkedCount ?? r.totalChecked ?? null, entries };
}

// ---------- utilitários locais ----------
function todayIso() {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}
function fmtDate(iso) {
  if (!iso) return '—';
  const [y, m, d] = String(iso).slice(0, 10).split('-');
  return `${d}/${m}/${y}`;
}
function qs(obj) {
  const p = new URLSearchParams();
  for (const [k, v] of Object.entries(obj)) if (v !== '' && v != null) p.set(k, v);
  const s = p.toString();
  return s ? `?${s}` : '';
}
function msgOf(e) {
  if (e instanceof ApiError) return (e.body && e.body.message) || e.message || 'Erro ao falar com o servidor.';
  return 'Não foi possível concluir a operação. Tente novamente.';
}
function getRoot(el) {
  return el && el.querySelector ? el : document.querySelector('dialog[open]');
}
function sortRows(items, sort, getters) {
  const g = getters[sort.key];
  const dir = sort.dir === 'asc' ? 1 : -1;
  return [...items].sort((a, b) => {
    const x = g(a), y = g(b);
    if (typeof x === 'number' && typeof y === 'number') return (x - y) * dir;
    return String(x ?? '').localeCompare(String(y ?? ''), 'pt-BR') * dir;
  });
}
function sortHead(state, key, label, cls = '') {
  const arrow = state.sort.key === key ? (state.sort.dir === 'asc' ? ' ▲' : ' ▼') : '';
  return `<th class="th-sort ${cls}" data-sort="${key}">${label}${arrow}</th>`;
}
function toggleSortState(state, key, defaultDir = 'asc') {
  state.sort = state.sort.key === key
    ? { key, dir: state.sort.dir === 'asc' ? 'desc' : 'asc' }
    : { key, dir: defaultDir };
}

// ---------- página ----------
export async function render(container, params = {}) {
  const onExtract = params.sub === 'extrato' || params.id === 'extrato';
  const idNum = Number(params.id);
  const ingredientId = Number.isInteger(idNum) && idNum > 0 ? idNum : null;

  container.innerHTML = `
    <div class="page-header">
      <div>
        <h1>Estoque</h1>
        <p class="subtitle">Saldo e custo médio nascem do extrato de movimentos.</p>
      </div>
      <button class="btn btn-sm" id="btn-reconcile" title="Compara os saldos guardados com o extrato">Conferir estoque</button>
    </div>
    <nav class="tabs">
      <a class="tab ${onExtract ? '' : 'tab-active'}" href="#/estoque">Saldo</a>
      <a class="tab ${onExtract ? 'tab-active' : ''}" href="#/estoque/extrato">Extrato</a>
    </nav>
    <div id="tab"></div>`;

  const tabEl = container.querySelector('#tab');
  let reloadBalance = null;
  container.querySelector('#btn-reconcile').onclick = () => openReconciliation(() => (reloadBalance ? reloadBalance() : null));

  if (onExtract) await renderMovements(tabEl, ingredientId);
  else reloadBalance = await renderBalance(tabEl);
}

// ================= ABA SALDO =================
async function renderBalance(tabEl) {
  const state = { search: '', active: 'true', below: false, rows: [], sort: { key: 'name', dir: 'asc' } };

  tabEl.innerHTML = `
    <div class="toolbar">
      <input type="search" id="f-search" placeholder="Buscar ingrediente…">
      <select id="f-active">
        <option value="true">Somente ativos</option>
        <option value="">Todos</option>
        <option value="false">Somente inativos</option>
      </select>
      <label><input type="checkbox" id="f-below"> Somente abaixo do mínimo</label>
    </div>
    <div id="list"></div>`;
  const listEl = tabEl.querySelector('#list');

  const getters = {
    name: (r) => r.name,
    category: (r) => r.category,
    stock: (r) => r.stock,
    min: (r) => r.min,
    avg: (r) => r.avg,
    value: (r) => r.value,
  };

  function renderList() {
    if (!state.rows.length) {
      listEl.innerHTML = (state.search || state.below || state.active !== 'true')
        ? '<div class="state">Nenhum ingrediente encontrado para esses filtros.</div>'
        : '<div class="state">Nenhum ingrediente cadastrado ainda. Cadastre ingredientes e registre uma compra para ter saldo.</div>';
      return;
    }
    const rows = sortRows(state.rows, state.sort, getters);
    listEl.innerHTML = `
      <div class="card">
        <table>
          <thead><tr>
            ${sortHead(state, 'name', 'Ingrediente')}${sortHead(state, 'category', 'Categoria')}
            ${sortHead(state, 'stock', 'Saldo', 'num')}${sortHead(state, 'min', 'Mínimo', 'num')}
            ${sortHead(state, 'avg', 'Custo médio', 'num')}${sortHead(state, 'value', 'Valor em estoque', 'num')}
            <th></th>
          </tr></thead>
          <tbody>
            ${rows.map((r) => `
              <tr class="${r.active ? '' : 'row-inactive'}">
                <td>${esc(r.name)} ${r.active ? '' : '<span class="badge badge-off">Inativo</span>'}
                    ${r.below ? '<span class="badge badge-warn">Abaixo do mínimo</span>' : ''}</td>
                <td>${esc(r.category) || '<span class="hint">—</span>'}</td>
                <td class="num">${formatQuantity(r.stock, r.baseUnit)}</td>
                <td class="num">${r.min > 0 ? formatQuantity(r.min, r.baseUnit) : '—'}</td>
                <td class="num">${r.avg > 0 ? formatCostPerUnit(r.avg, r.baseUnit) : '—'}</td>
                <td class="num">${formatCurrency(r.value)}</td>
                <td class="actions">
                  <button class="btn btn-sm" data-adjust="${r.id}">Ajustar</button>
                  <button class="btn btn-sm" data-loss="${r.id}">Registrar perda</button>
                  <a class="btn btn-sm" href="#/estoque/${r.id}/extrato">Ver extrato</a>
                </td>
              </tr>`).join('')}
          </tbody>
        </table>
      </div>`;
  }

  async function load() {
    listEl.innerHTML = '<div class="state">Carregando saldos…</div>';
    try {
      const data = await api('GET', '/api/stock/balance' + qs({
        search: state.search.trim(),
        active: state.active,
        belowMinimum: state.below ? 'true' : '',
      }));
      state.rows = data.map(normBalance);
      renderList();
    } catch (e) {
      listEl.innerHTML = `<div class="state state-error">${esc(msgOf(e))} <button class="btn btn-sm" id="retry">Tentar de novo</button></div>`;
      listEl.querySelector('#retry').onclick = load;
    }
  }

  tabEl.querySelector('#f-search').oninput = debounce((ev) => { state.search = ev.target.value; load(); }, 300);
  tabEl.querySelector('#f-active').onchange = (ev) => { state.active = ev.target.value; load(); };
  tabEl.querySelector('#f-below').onchange = (ev) => { state.below = ev.target.checked; load(); };
  listEl.addEventListener('click', (ev) => {
    const sortTh = ev.target.closest('[data-sort]');
    if (sortTh) {
      toggleSortState(state, sortTh.dataset.sort, ['stock', 'value', 'avg'].includes(sortTh.dataset.sort) ? 'desc' : 'asc');
      renderList();
      return;
    }
    const adj = ev.target.closest('[data-adjust]');
    const loss = ev.target.closest('[data-loss]');
    const pick = (btn) => state.rows.find((r) => String(r.id) === btn.dataset.adjust || String(r.id) === btn.dataset.loss);
    if (adj) openMovement('adjust', pick(adj), load);
    if (loss) openMovement('loss', pick(loss), load);
  });

  await load();
  return load;
}

// ---------- ajuste e perda ----------
function openMovement(kind, row, reload) {
  if (!row) return;
  const isAdjust = kind === 'adjust';
  const today = todayIso();
  const units = UNIT_OPTIONS[row.baseUnit];
  let root = null;

  openFormDialog({
    title: isAdjust ? `Ajustar estoque — ${row.name}` : `Registrar perda — ${row.name}`,
    submitLabel: 'Revisar e confirmar',
    bodyHtml: `
      <p>Saldo atual: <strong>${formatQuantity(row.stock, row.baseUnit)}</strong></p>
      ${isAdjust ? `
        <div class="field">
          <label>Tipo de ajuste</label>
          <select name="direction">
            <option value="INCREASE">Aumentar saldo</option>
            <option value="DECREASE">Diminuir saldo</option>
          </select>
          <div class="field-error" data-error-for="direction"></div>
        </div>` : ''}
      <div style="display:grid;grid-template-columns:2fr 1fr;gap:8px">
        <div class="field">
          <label>Quantidade</label>
          <input name="quantity" inputmode="decimal" autocomplete="off">
          <div class="field-error" data-error-for="quantity"></div>
        </div>
        <div class="field">
          <label>Unidade</label>
          <select name="unit" ${units.length === 1 ? 'disabled' : ''}>
            ${units.map((u) => `<option value="${u}">${UNIT_TEXT[u]}</option>`).join('')}
          </select>
          <div class="field-error" data-error-for="unit"></div>
        </div>
      </div>
      <div class="field">
        <label>Data do movimento</label>
        <input type="date" name="occurredOn" value="${today}" max="${today}">
        <div class="field-error" data-error-for="occurredOn"></div>
      </div>
      <div class="field">
        <label>${isAdjust ? 'Justificativa' : 'Motivo da perda'} (obrigatório)</label>
        <textarea name="reason" maxlength="300" rows="2"></textarea>
        <div class="field-error" data-error-for="reason"></div>
      </div>
      <p class="hint">Antes de gravar você verá um resumo para confirmar.</p>`,
    onReady: (el) => { root = getRoot(el); },
    onSubmit: async (el) => {
      root = getRoot(el) || root;
      const q = parseDecimal(root.querySelector('[name=quantity]').value);
      if (q == null || Number.isNaN(q)) {
        throw new ApiError({
          code: 'VALIDATION_ERROR', message: 'Corrija os campos destacados.',
          fieldErrors: { quantity: 'Informe um número válido.' },
        }, 400);
      }
      const unit = root.querySelector('[name=unit]').value;
      const occurredOn = root.querySelector('[name=occurredOn]').value;
      const reason = root.querySelector('[name=reason]').value.trim();
      const direction = isAdjust ? root.querySelector('[name=direction]').value : null;

      const payload = { ingredientId: row.id, quantity: q, unit, occurredOn, reason };
      if (isAdjust) payload.direction = direction;

      const qtyText = `${root.querySelector('[name=quantity]').value.trim()} ${UNIT_TEXT[unit]}`;
      const action = isAdjust
        ? (direction === 'INCREASE' ? `aumentar ${qtyText}` : `diminuir ${qtyText}`)
        : `registrar perda de ${qtyText}`;
      const ok = await confirmDialog({
        title: isAdjust ? 'Confirmar ajuste de estoque' : 'Confirmar perda',
        message: `Ingrediente: ${row.name}. Saldo atual: ${formatQuantity(row.stock, row.baseUnit)}. ` +
          `Operação: ${action} em ${fmtDate(occurredOn)}. Motivo: “${reason || '(não informado)'}”. ` +
          'O novo saldo será calculado e validado pelo sistema ao gravar.',
        confirmLabel: isAdjust ? 'Confirmar ajuste' : 'Confirmar perda',
        danger: !isAdjust || direction === 'DECREASE',
      });
      if (!ok) {
        throw new ApiError({
          code: 'CANCELLED', message: 'Nada foi registrado. Revise os dados ou feche a janela.', fieldErrors: {},
        }, 0);
      }
      await api('POST', isAdjust ? '/api/stock/adjustments' : '/api/stock/losses', payload);
      toast(isAdjust ? 'Ajuste registrado.' : 'Perda registrada.', 'success');
      await reload();
    },
  });
}

// ---------- conferência (reconciliação) ----------
async function openReconciliation(afterFix) {
  let result;
  try {
    result = normRecon(await api('GET', '/api/stock/reconciliation'));
  } catch (e) {
    toast(msgOf(e), 'error');
    return;
  }
  const hasIssues = result.entries.length > 0;
  const checkedText = result.checked == null ? '' : `${result.checked} ingrediente(s) conferido(s). `;

  const q = (v, u) => (v == null ? '—' : formatQuantity(Number(v), u));
  const c = (v, u) => (v == null ? '—' : formatCostPerUnit(Number(v), u));

  openFormDialog({
    title: 'Conferência do estoque',
    wide: true,
    submitLabel: hasIssues ? 'Corrigir divergências' : 'Fechar',
    bodyHtml: hasIssues ? `
      <p>${checkedText}<strong>${result.entries.length}</strong> com divergência entre o valor guardado e o extrato:</p>
      <table>
        <thead><tr><th>Ingrediente</th><th class="num">Saldo guardado</th><th class="num">Saldo esperado</th>
          <th class="num">Custo guardado</th><th class="num">Custo esperado</th></tr></thead>
        <tbody>
          ${result.entries.map((e) => `
            <tr><td>${esc(e.name)}</td>
              <td class="num">${q(e.storedStock, e.baseUnit)}</td><td class="num">${q(e.expectedStock, e.baseUnit)}</td>
              <td class="num">${c(e.storedCost, e.baseUnit)}</td><td class="num">${c(e.expectedCost, e.baseUnit)}</td></tr>`).join('')}
        </tbody>
      </table>
      <p class="hint">“Corrigir” regrava saldo e custo médio a partir do extrato. O extrato em si não é alterado.</p>`
      : `<div class="state" style="color:var(--green)">${checkedText}Nenhuma divergência: saldos e custos médios conferem com o extrato.</div>`,
    onSubmit: async () => {
      if (!hasIssues) return;
      const ok = await confirmDialog({
        title: 'Corrigir saldos e custos?',
        message: `Serão corrigidos ${result.entries.length} ingrediente(s) com base no extrato de movimentos.`,
        confirmLabel: 'Corrigir',
        danger: true,
      });
      if (!ok) {
        throw new ApiError({ code: 'CANCELLED', message: 'Nada foi corrigido.', fieldErrors: {} }, 0);
      }
      await api('POST', '/api/stock/reconciliation');
      toast('Saldos e custos corrigidos a partir do extrato.', 'success');
      await afterFix();
    },
  });
}

// ================= ABA EXTRATO =================
async function renderMovements(tabEl, initialIngredientId) {
  const state = {
    filters: { ingredientId: initialIngredientId ? String(initialIngredientId) : '', type: '', from: '', to: '' },
    rows: [],
    ingredients: [],
  };

  tabEl.innerHTML = `
    <div class="toolbar">
      <label>Ingrediente <select id="f-ingredient"><option value="">Todos</option></select></label>
      <label>Tipo <select id="f-type">
        <option value="">Todos</option>
        ${Object.entries(TYPES).map(([k, v]) => `<option value="${k}">${v.label}</option>`).join('')}
      </select></label>
      <label>De <input type="date" id="f-from"></label>
      <label>Até <input type="date" id="f-to"></label>
      <button class="btn btn-sm" id="btn-clear">Limpar filtros</button>
    </div>
    <div id="list"></div>`;
  const listEl = tabEl.querySelector('#list');
  const ingEl = tabEl.querySelector('#f-ingredient');
  const typeEl = tabEl.querySelector('#f-type');
  const fromEl = tabEl.querySelector('#f-from');
  const toEl = tabEl.querySelector('#f-to');

  function hasFilters() {
    return Object.values(state.filters).some(Boolean);
  }

  function origin(m) {
    if (m.sourceType === 'PURCHASE') return `<a href="#/compras">Compra #${m.sourceId}</a>`;
    if (m.sourceType === 'PRODUCTION') return `Produção #${m.sourceId}`;
    return 'Manual';
  }

  function renderList() {
    if (!state.rows.length) {
      listEl.innerHTML = hasFilters()
        ? '<div class="state">Nenhum movimento encontrado para esses filtros.</div>'
        : '<div class="state">Ainda não há movimentos. Registre uma compra ou um ajuste para começar o extrato.</div>';
      return;
    }
    const limitWarn = state.rows.length >= MOVEMENT_LIMIT
      ? `<div class="state">Mostrando os ${MOVEMENT_LIMIT} movimentos mais recentes. Use os filtros para ver períodos ou ingredientes específicos.</div>`
      : '';
    listEl.innerHTML = `
      ${limitWarn}
      <div class="card">
        <table>
          <thead><tr><th>Data</th><th>Ingrediente</th><th>Tipo</th><th class="num">Quantidade</th><th>Origem</th><th>Justificativa</th></tr></thead>
          <tbody>
            ${state.rows.map((m) => {
              const t = TYPES[m.type] || { label: m.type, cls: 'badge-off' };
              const sign = m.qty >= 0 ? '+' : '−';
              return `
              <tr>
                <td>${formatDateTime(m.at)}</td>
                <td>${esc(m.name)}</td>
                <td><span class="badge ${t.cls}">${t.label}</span></td>
                <td class="num ${m.qty >= 0 ? 'qty-in' : 'qty-out'}">${sign}${formatQuantity(Math.abs(m.qty), m.baseUnit)}</td>
                <td>${origin(m)}</td>
                <td>${esc(m.reason) || '<span class="hint">—</span>'}</td>
              </tr>`;
            }).join('')}
          </tbody>
        </table>
      </div>`;
  }

  async function load() {
    listEl.innerHTML = '<div class="state">Carregando extrato…</div>';
    try {
      const f = state.filters;
      const data = await api('GET', '/api/stock/movements' + qs({
        ingredientId: f.ingredientId, type: f.type, from: f.from, to: f.to, limit: MOVEMENT_LIMIT,
      }));
      state.rows = data.map(normMovement);
      renderList();
    } catch (e) {
      listEl.innerHTML = `<div class="state state-error">${esc(msgOf(e))} <button class="btn btn-sm" id="retry">Tentar de novo</button></div>`;
      listEl.querySelector('#retry').onclick = load;
    }
  }

  try {
    state.ingredients = (await api('GET', '/api/ingredients')).map(normIngredient);
    ingEl.innerHTML = '<option value="">Todos</option>' +
      state.ingredients.map((i) => `<option value="${i.id}">${esc(i.name)}${i.active ? '' : ' (inativo)'}</option>`).join('');
    ingEl.value = state.filters.ingredientId;
  } catch (e) {
    toast(msgOf(e), 'error');
  }

  ingEl.onchange = () => { state.filters.ingredientId = ingEl.value; load(); };
  typeEl.onchange = () => { state.filters.type = typeEl.value; load(); };
  fromEl.onchange = () => { state.filters.from = fromEl.value; load(); };
  toEl.onchange = () => { state.filters.to = toEl.value; load(); };
  tabEl.querySelector('#btn-clear').onclick = () => {
    state.filters = { ingredientId: '', type: '', from: '', to: '' };
    ingEl.value = ''; typeEl.value = ''; fromEl.value = ''; toEl.value = '';
    load();
  };

  await load();
}