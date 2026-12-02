// Histórico de produção (M5): lista e detalhe. Lê somente snapshots gravados na confirmação.
import { api } from '../api.js';
import { esc, toast } from '../ui.js';
import { formatQuantity, formatCurrency, formatCostPerUnit, formatDateTime } from '../format.js';

const BASE = '/api'; // ajuste aqui se o api.js já prefixar '/api'

// ---- normalização (único ponto a mexer se o DTO mudar)
function normSummary(p) {
  return {
    id: p.id,
    date: p.productionDate,
    product: p.product,
    recipeVersion: p.recipeVersion,
    requested: Number(p.requestedQuantity),
    produced: Number(p.producedQuantity),
    totalCost: Number(p.totalCost),
    unitCost: Number(p.unitCost),
    status: p.status,
  };
}

function normDetail(p) {
  return {
    id: p.id,
    date: p.productionDate,
    product: p.product,
    recipeVersion: p.recipeVersion,
    recipeYield: Number(p.recipeYield),
    scaleFactor: Number(p.scaleFactor),
    requested: Number(p.requestedQuantity),
    produced: Number(p.producedQuantity),
    measuredWeight: p.measuredWeight == null ? null : Number(p.measuredWeight),
    status: p.status,
    directCost: Number(p.directCost),
    additionalCosts: Number(p.additionalCosts),
    totalCost: Number(p.totalCost),
    unitCost: Number(p.unitCost),
    createdAt: p.createdAt,
    items: (p.items || []).map((i) => ({
      ingredientId: i.ingredientId,
      name: i.ingredient,
      baseUnit: i.baseUnit,
      planned: Number(i.plannedQuantity),
      actual: Number(i.actualQuantity),
      unitCost: Number(i.unitCost),
      totalCost: Number(i.totalCost),
    })),
  };
}

// ---- formatação local
const money4 = new Intl.NumberFormat('pt-BR', {
  style: 'currency', currency: 'BRL', minimumFractionDigits: 4, maximumFractionDigits: 4,
});
const fmtMoney4 = (v) => money4.format(v);
const fmtQty = (v) => Number(v).toLocaleString('pt-BR', { maximumFractionDigits: 4 });
function fmtDate(iso) {
  const [y, m, d] = String(iso).split('-');
  return `${d}/${m}/${y}`;
}
function statusBadge(status) {
  return status === 'CONFIRMED'
    ? '<span class="badge badge-ok">Confirmada</span>'
    : '<span class="badge badge-off">Rascunho</span>';
}
function qs(params) {
  const q = Object.entries(params)
    .filter(([, v]) => v !== '' && v != null)
    .map(([k, v]) => `${encodeURIComponent(k)}=${encodeURIComponent(v)}`)
    .join('&');
  return q ? `?${q}` : '';
}
function errMessage(e) {
  return (e && e.body && e.body.message) || (e && e.message) || 'Erro inesperado.';
}

export async function render(container, params) {
  if (params && params.id) {
    return renderDetail(container, params.id);
  }
  return renderList(container);
}

// ======================================================================== lista
async function renderList(container) {
  const state = { from: '', to: '', productId: '', sort: { key: 'date', dir: 'desc' }, items: [] };

  container.innerHTML = `
    <div class="page-header">
      <div>
        <h1>Histórico de produção</h1>
        <p class="subtitle">Valores e custos da data de cada produção. Não mudam se preços ou receitas mudarem depois.</p>
      </div>
    </div>
    <div class="toolbar">
      <label>De <input type="date" id="h-from"></label>
      <label>Até <input type="date" id="h-to"></label>
      <label>Produto <select id="h-product"><option value="">Todos</option></select></label>
    </div>
    <div class="card" id="h-body"><div class="state">Carregando…</div></div>`;

  const body = container.querySelector('#h-body');

  try {
    const products = await api('GET', `${BASE}/products`);
    const sel = container.querySelector('#h-product');
    products.forEach((p) => sel.insertAdjacentHTML('beforeend',
      `<option value="${esc(String(p.id))}">${esc(p.name)}${p.active === false ? ' (inativo)' : ''}</option>`));
  } catch (e) {
    toast(`Não foi possível carregar os produtos para o filtro: ${errMessage(e)}`, 'error');
  }

  function draw() {
    if (!state.items.length) {
      body.innerHTML = `<div class="state">Nenhuma produção encontrada para este filtro.
        Confirme uma produção em <a href="#/producao">Produção</a> para ela aparecer aqui.</div>`;
      return;
    }
    const { key, dir } = state.sort;
    const sorted = [...state.items].sort((a, b) => {
      const x = a[key]; const y = b[key];
      const c = typeof x === 'string' ? x.localeCompare(y, 'pt-BR') : x - y;
      return (dir === 'asc' ? c : -c) || (b.id - a.id);
    });
    const th = (k, label, cls = '') =>
      `<th class="th-sort ${cls}" data-sort="${k}">${label}${key === k ? (dir === 'asc' ? ' ▲' : ' ▼') : ''}</th>`;
    body.innerHTML = `
      <table>
        <thead><tr>
          ${th('date', 'Data')}${th('product', 'Produto')}${th('recipeVersion', 'Receita', 'num')}
          ${th('requested', 'Solicitado', 'num')}${th('produced', 'Produzido', 'num')}
          ${th('totalCost', 'Custo total', 'num')}${th('unitCost', 'Custo unitário', 'num')}<th>Status</th>
        </tr></thead>
        <tbody>
          ${sorted.map((p) => `
            <tr class="clickable" data-id="${p.id}">
              <td><a href="#/historico/${p.id}">${esc(fmtDate(p.date))}</a></td>
              <td>${esc(p.product)}</td>
              <td class="num">v${p.recipeVersion}</td>
              <td class="num">${esc(fmtQty(p.requested))}</td>
              <td class="num">${esc(fmtQty(p.produced))}</td>
              <td class="num">${esc(formatCurrency(p.totalCost))}</td>
              <td class="num">${esc(fmtMoney4(p.unitCost))}</td>
              <td>${statusBadge(p.status)}</td>
            </tr>`).join('')}
        </tbody>
      </table>`;
  }

  async function load() {
    body.innerHTML = '<div class="state">Carregando…</div>';
    try {
      const data = await api('GET', `${BASE}/productions${qs({
        from: state.from, to: state.to, productId: state.productId,
      })}`);
      state.items = data.map(normSummary);
      draw();
    } catch (e) {
      body.innerHTML = `<div class="state state-error">${esc(errMessage(e))}</div>`;
    }
  }

  container.querySelector('#h-from').addEventListener('change', (ev) => { state.from = ev.target.value; load(); });
  container.querySelector('#h-to').addEventListener('change', (ev) => { state.to = ev.target.value; load(); });
  container.querySelector('#h-product').addEventListener('change', (ev) => { state.productId = ev.target.value; load(); });

  body.addEventListener('click', (ev) => {
    const th = ev.target.closest('th[data-sort]');
    if (th) {
      const k = th.dataset.sort;
      state.sort = state.sort.key === k
        ? { key: k, dir: state.sort.dir === 'asc' ? 'desc' : 'asc' }
        : { key: k, dir: k === 'product' ? 'asc' : 'desc' };
      draw();
      return;
    }
    const tr = ev.target.closest('tr[data-id]');
    if (tr && !ev.target.closest('a')) {
      location.hash = `#/historico/${tr.dataset.id}`;
    }
  });

  await load();
}

// ====================================================================== detalhe
async function renderDetail(container, id) {
  container.innerHTML = '<div class="state">Carregando…</div>';
  let p;
  try {
    p = normDetail(await api('GET', `${BASE}/productions/${encodeURIComponent(id)}`));
  } catch (e) {
    container.innerHTML = `
      <a class="back-link" href="#/historico">← Voltar ao histórico</a>
      <div class="state state-error">${esc(errMessage(e))}</div>`;
    return;
  }

  const kpi = (label, value) => `<div class="hist-kpi"><div class="k">${esc(label)}</div><div class="v">${value}</div></div>`;

  container.innerHTML = `
    <a class="back-link" href="#/historico">← Voltar ao histórico</a>
    <div class="page-header">
      <div>
        <h1>${esc(p.product)} — ${esc(fmtDate(p.date))} ${statusBadge(p.status)}</h1>
        <p class="subtitle">Produção #${p.id} · receita v${p.recipeVersion} · registrada em ${esc(formatDateTime(p.createdAt))}</p>
      </div>
    </div>

    <div class="hist-note">Todos os valores abaixo são os <strong>da data da produção</strong>.
      Novas compras, mudanças de preço ou de receita não alteram este registro.</div>

    <div class="hist-grid">
      ${kpi('Solicitado', `${esc(fmtQty(p.requested))} un`)}
      ${kpi('Produzido', `${esc(fmtQty(p.produced))} un`)}
      ${kpi('Rendimento da receita', `${esc(fmtQty(p.recipeYield))} un`)}
      ${kpi('Fator de escala', esc(fmtQty(p.scaleFactor)))}
      ${kpi('Peso medido', p.measuredWeight == null ? 'Não informado' : esc(formatQuantity(p.measuredWeight, 'G')))}
    </div>

    <div class="hist-grid">
      ${kpi('Custo direto (ingredientes)', esc(formatCurrency(p.directCost)))}
      ${kpi('Custos adicionais', esc(formatCurrency(p.additionalCosts)))}
      ${kpi('Custo total', esc(formatCurrency(p.totalCost)))}
      ${kpi('Custo unitário', esc(fmtMoney4(p.unitCost)))}
    </div>

    <h3 class="section-title">Ingredientes</h3>
    <div class="card">
      <table>
        <thead><tr>
          <th>Ingrediente</th><th class="num">Planejado</th><th class="num">Real</th>
          <th class="num">Custo na época</th><th class="num">Custo da linha</th><th></th>
        </tr></thead>
        <tbody>
          ${p.items.map((i) => `
            <tr>
              <td>${esc(i.name)}</td>
              <td class="num">${esc(formatQuantity(i.planned, i.baseUnit))}</td>
              <td class="num">${esc(formatQuantity(i.actual, i.baseUnit))}
                ${i.actual !== i.planned ? '<span class="badge badge-warn">ajustado</span>' : ''}</td>
              <td class="num">${esc(formatCostPerUnit(i.unitCost, i.baseUnit))}</td>
              <td class="num">${esc(formatCurrency(i.totalCost))}</td>
              <td><a href="#/estoque/${i.ingredientId}/extrato">Ver extrato</a></td>
            </tr>`).join('')}
        </tbody>
      </table>
    </div>`;
}
