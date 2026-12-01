// Tela Compras (M3 frontend) — #/compras
// O frontend só exibe e formata. A prévia de custo é informativa; quem decide é o backend.
import { api, ApiError } from '../api.js';
import { esc, toast, parseDecimal, openFormDialog } from '../ui.js';
import { formatQuantity, formatCurrency, formatCostPerUnit } from '../format.js';

const UNIT_OPTIONS = { G: ['G', 'KG'], ML: ['ML', 'L'], UN: ['UN'] };
const UNIT_TEXT = { G: 'g', KG: 'kg', ML: 'mL', L: 'L', UN: 'un' };
const FACTOR_TO_BASE = { G: 1, KG: 1000, ML: 1, L: 1000, UN: 1 }; // só para a prévia

// ---------- normalização das respostas (ajustar aqui se algum nome de campo divergir) ----------
function normIngredient(i) {
  return { id: i.id, name: i.name, baseUnit: i.baseUnit, active: i.active !== false, allowFraction: !!i.allowFraction };
}
function normItem(i) {
  return {
    ingredientId: i.ingredientId,
    name: i.ingredientName ?? i.ingredient ?? '',
    baseUnit: i.baseUnit,
    qty: Number(i.quantityBase ?? i.quantity),
    total: Number(i.totalCost),
    unitCost: Number(i.unitCostBase ?? i.unitCost),
  };
}
function normPurchase(p) {
  const items = (p.items || []).map(normItem);
  return {
    id: p.id,
    date: p.purchaseDate,
    notes: p.notes || '',
    total: Number(p.totalAmount),
    count: p.itemCount ?? (p.items ? p.items.length : null),
    items,
  };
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

// ---------- página ----------
export async function render(container) {
  const state = {
    filters: { from: '', to: '', ingredientId: '' },
    rows: [],
    ingredients: [],
    sort: { key: 'date', dir: 'desc' },
  };

  container.innerHTML = `
    <div class="page-header">
      <div>
        <h1>Compras</h1>
        <p class="subtitle">Cada compra gera entradas no estoque e atualiza o custo médio.</p>
      </div>
      <button class="btn btn-primary" id="btn-new">Nova compra</button>
    </div>
    <div class="toolbar">
      <label>De <input type="date" id="f-from"></label>
      <label>Até <input type="date" id="f-to"></label>
      <label>Ingrediente <select id="f-ingredient"><option value="">Todos</option></select></label>
      <button class="btn btn-sm" id="btn-clear">Limpar filtros</button>
    </div>
    <div id="list"></div>`;

  const listEl = container.querySelector('#list');
  const fromEl = container.querySelector('#f-from');
  const toEl = container.querySelector('#f-to');
  const ingEl = container.querySelector('#f-ingredient');

  const getters = {
    date: (r) => r.date,
    notes: (r) => r.notes,
    count: (r) => (r.count == null ? -1 : r.count),
    total: (r) => r.total,
  };

  function hasFilters() {
    const f = state.filters;
    return !!(f.from || f.to || f.ingredientId);
  }

  function th(key, label, cls = '') {
    const arrow = state.sort.key === key ? (state.sort.dir === 'asc' ? ' ▲' : ' ▼') : '';
    return `<th class="th-sort ${cls}" data-sort="${key}">${label}${arrow}</th>`;
  }

  function renderList() {
    if (!state.rows.length) {
      listEl.innerHTML = hasFilters()
        ? '<div class="state">Nenhuma compra encontrada para esses filtros.</div>'
        : '<div class="state">Nenhuma compra registrada ainda. Clique em “Nova compra” para lançar a primeira.</div>';
      return;
    }
    const rows = sortRows(state.rows, state.sort, getters);
    listEl.innerHTML = `
      <div class="card">
        <table>
          <thead><tr>
            ${th('date', 'Data')}${th('notes', 'Observações')}${th('count', 'Itens', 'num')}${th('total', 'Total', 'num')}<th></th>
          </tr></thead>
          <tbody>
            ${rows.map((r) => `
              <tr data-id="${r.id}">
                <td>${fmtDate(r.date)}</td>
                <td>${esc(r.notes) || '<span class="hint">—</span>'}</td>
                <td class="num">${r.count == null ? '—' : r.count}</td>
                <td class="num">${formatCurrency(r.total)}</td>
                <td class="actions"><button class="btn btn-sm" data-view="${r.id}">Ver</button></td>
              </tr>`).join('')}
          </tbody>
        </table>
      </div>`;
  }

  async function load() {
    listEl.innerHTML = '<div class="state">Carregando compras…</div>';
    try {
      const data = await api('GET', '/api/purchases' + qs(state.filters));
      state.rows = data.map(normPurchase);
      renderList();
    } catch (e) {
      listEl.innerHTML = `<div class="state state-error">${esc(msgOf(e))} <button class="btn btn-sm" id="retry">Tentar de novo</button></div>`;
      listEl.querySelector('#retry').onclick = load;
    }
  }

  async function loadIngredients() {
    try {
      state.ingredients = (await api('GET', '/api/ingredients')).map(normIngredient);
      ingEl.innerHTML = '<option value="">Todos</option>' +
        state.ingredients.map((i) => `<option value="${i.id}">${esc(i.name)}${i.active ? '' : ' (inativo)'}</option>`).join('');
    } catch (e) {
      toast(msgOf(e), 'error');
    }
  }

  // eventos
  fromEl.onchange = () => { state.filters.from = fromEl.value; load(); };
  toEl.onchange = () => { state.filters.to = toEl.value; load(); };
  ingEl.onchange = () => { state.filters.ingredientId = ingEl.value; load(); };
  container.querySelector('#btn-clear').onclick = () => {
    state.filters = { from: '', to: '', ingredientId: '' };
    fromEl.value = ''; toEl.value = ''; ingEl.value = '';
    load();
  };
  container.querySelector('#btn-new').onclick = () => openNewPurchase(state.ingredients, load);
  listEl.addEventListener('click', (ev) => {
    const sortTh = ev.target.closest('[data-sort]');
    if (sortTh) {
      const key = sortTh.dataset.sort;
      state.sort = state.sort.key === key
        ? { key, dir: state.sort.dir === 'asc' ? 'desc' : 'asc' }
        : { key, dir: key === 'date' || key === 'total' ? 'desc' : 'asc' };
      renderList();
      return;
    }
    const view = ev.target.closest('[data-view]');
    if (view) openDetail(Number(view.dataset.view));
  });

  await loadIngredients();
  await load();
}

// ---------- detalhe (somente leitura) ----------
async function openDetail(id) {
  try {
    const p = normPurchase(await api('GET', `/api/purchases/${id}`));
    openFormDialog({
      title: `Compra #${p.id} — ${fmtDate(p.date)}`,
      wide: true,
      submitLabel: 'Fechar',
      bodyHtml: `
        ${p.notes ? `<p><strong>Observações:</strong> ${esc(p.notes)}</p>` : ''}
        <table>
          <thead><tr><th>Ingrediente</th><th class="num">Quantidade</th><th class="num">Total pago</th><th class="num">Custo unitário</th></tr></thead>
          <tbody>
            ${p.items.map((i) => `
              <tr>
                <td>${esc(i.name)}</td>
                <td class="num">${formatQuantity(i.qty, i.baseUnit)}</td>
                <td class="num">${formatCurrency(i.total)}</td>
                <td class="num">${formatCostPerUnit(i.unitCost, i.baseUnit)}</td>
              </tr>`).join('')}
          </tbody>
          <tfoot><tr><td colspan="2"><strong>Total da compra</strong></td><td class="num"><strong>${formatCurrency(p.total)}</strong></td><td></td></tr></tfoot>
        </table>
        <p class="hint">Compra confirmada não é editada nem apagada. Para corrigir, use um ajuste de estoque.</p>`,
      onSubmit: async () => {},
    });
  } catch (e) {
    toast(msgOf(e), 'error');
  }
}

// ---------- nova compra ----------
function openNewPurchase(allIngredients, onDone) {
  const ingredients = allIngredients.filter((i) => i.active);
  if (!ingredients.length) {
    toast('Cadastre ao menos um ingrediente ativo antes de registrar uma compra.', 'error');
    return;
  }
  const byId = new Map(ingredients.map((i) => [String(i.id), i]));
  const today = todayIso();
  let root = null;

  const ingOptions = '<option value="">Selecione…</option>' +
    ingredients.map((i) => `<option value="${i.id}">${esc(i.name)}</option>`).join('');

  function rowHtml() {
    return `
      <div class="pitem" data-row>
        <div class="field">
          <label>Ingrediente</label>
          <select name="ingredientId">${ingOptions}</select>
          <div class="field-error" data-f="ingredientId"></div>
        </div>
        <div class="field">
          <label>Quantidade</label>
          <input name="quantity" inputmode="decimal" autocomplete="off">
          <div class="field-error" data-f="quantity"></div>
        </div>
        <div class="field">
          <label>Unidade</label>
          <select name="unit" disabled><option value="">—</option></select>
          <div class="field-error" data-f="unit"></div>
        </div>
        <div class="field">
          <label>Total pago (R$)</label>
          <input name="totalCost" inputmode="decimal" autocomplete="off" placeholder="0,00">
          <div class="field-error" data-f="totalCost"></div>
        </div>
        <button type="button" class="btn btn-sm" data-remove title="Remover item">Remover</button>
        <p class="hint pitem-prev" data-prev></p>
      </div>`;
  }

  function reindex() {
    const rows = root.querySelectorAll('[data-row]');
    rows.forEach((row, idx) => {
      row.querySelectorAll('[data-f]').forEach((el) => {
        el.dataset.errorFor = `items[${idx}].${el.dataset.f}`;
      });
      row.querySelector('[data-remove]').disabled = rows.length === 1;
    });
  }

  function updateUnits(row) {
    const ing = byId.get(row.querySelector('[name=ingredientId]').value);
    const unitSel = row.querySelector('[name=unit]');
    if (!ing) {
      unitSel.innerHTML = '<option value="">—</option>';
      unitSel.disabled = true;
      return;
    }
    unitSel.innerHTML = UNIT_OPTIONS[ing.baseUnit].map((u) => `<option value="${u}">${UNIT_TEXT[u]}</option>`).join('');
    unitSel.disabled = UNIT_OPTIONS[ing.baseUnit].length === 1;
  }

  function updatePreview() {
    let sum = 0;
    root.querySelectorAll('[data-row]').forEach((row) => {
      const ing = byId.get(row.querySelector('[name=ingredientId]').value);
      const q = parseDecimal(row.querySelector('[name=quantity]').value);
      const t = parseDecimal(row.querySelector('[name=totalCost]').value);
      const unit = row.querySelector('[name=unit]').value;
      const prev = row.querySelector('[data-prev]');
      if (t != null && !Number.isNaN(t)) sum += t;
      if (ing && q > 0 && t != null && !Number.isNaN(t) && FACTOR_TO_BASE[unit]) {
        prev.textContent = `Prévia: ≈ ${formatCostPerUnit(t / (q * FACTOR_TO_BASE[unit]), ing.baseUnit)}`;
      } else {
        prev.textContent = '';
      }
    });
    root.querySelector('#total-preview').textContent = `Total informado: ${formatCurrency(sum)}`;
  }

  function addRow() {
    root.querySelector('#items').insertAdjacentHTML('beforeend', rowHtml());
    reindex();
    updatePreview();
  }

  openFormDialog({
    title: 'Nova compra',
    submitLabel: 'Registrar compra',
    wide: true,
    bodyHtml: `
      <div class="field">
        <label>Data da compra</label>
        <input type="date" name="purchaseDate" value="${today}" max="${today}">
        <div class="field-error" data-error-for="purchaseDate"></div>
      </div>
      <div class="field">
        <label>Observações (opcional)</label>
        <textarea name="notes" maxlength="500" rows="2"></textarea>
        <div class="field-error" data-error-for="notes"></div>
      </div>
      <div class="section-title">Itens</div>
      <div id="items"></div>
      <button type="button" class="btn btn-sm" id="add-item">+ Adicionar item</button>
      <p class="hint" id="total-preview"></p>
      <p class="hint">O estoque só muda quando você registrar a compra. Os custos mostrados aqui são só uma prévia; o valor oficial é calculado pelo sistema.</p>`,
    onReady: (el) => {
      root = getRoot(el);
      addRow();
      root.querySelector('#add-item').onclick = addRow;
      root.addEventListener('click', (ev) => {
        const rm = ev.target.closest('[data-remove]');
        if (!rm) return;
        const rows = root.querySelectorAll('[data-row]');
        if (rows.length > 1) {
          rm.closest('[data-row]').remove();
          reindex();
          updatePreview();
        }
      });
      root.addEventListener('change', (ev) => {
        if (ev.target.name === 'ingredientId') updateUnits(ev.target.closest('[data-row]'));
        updatePreview();
      });
      root.addEventListener('input', updatePreview);
    },
    onSubmit: async (el) => {
      root = getRoot(el) || root;
      const fieldErrors = {};
      const items = [];
      root.querySelectorAll('[data-row]').forEach((row, i) => {
        const sel = row.querySelector('[name=ingredientId]');
        const q = parseDecimal(row.querySelector('[name=quantity]').value);
        const t = parseDecimal(row.querySelector('[name=totalCost]').value);
        if (!sel.value) fieldErrors[`items[${i}].ingredientId`] = 'Selecione o ingrediente.';
        if (q == null || Number.isNaN(q)) fieldErrors[`items[${i}].quantity`] = 'Informe um número válido.';
        if (t == null || Number.isNaN(t)) fieldErrors[`items[${i}].totalCost`] = 'Informe um valor válido.';
        items.push({
          ingredientId: Number(sel.value),
          quantity: q,
          unit: row.querySelector('[name=unit]').value,
          totalCost: t,
        });
      });
      if (Object.keys(fieldErrors).length) {
        throw new ApiError({ code: 'VALIDATION_ERROR', message: 'Corrija os campos destacados.', fieldErrors }, 400);
      }
      const notes = root.querySelector('[name=notes]').value.trim();
      await api('POST', '/api/purchases', {
        purchaseDate: root.querySelector('[name=purchaseDate]').value,
        notes: notes || null,
        items,
      });
      toast('Compra registrada. Estoque e custo médio atualizados.', 'success');
      await onDone();
    },
  });
}