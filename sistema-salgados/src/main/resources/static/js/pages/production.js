// Tela Produção — simulação (M4) e confirmação (M5) — #/producao
// O frontend só exibe o que a API devolveu. Simular NUNCA baixa estoque.
import { api, ApiError } from '../api.js';
import { esc, toast, parseDecimal } from '../ui.js';
import { formatQuantity, formatCurrency, formatCostPerUnit } from '../format.js';
import { openConfirmProduction } from './production-confirm.js';

// ---------- normalização (ajustar aqui se algum nome de campo divergir) ----------
const normProduct = (p) => ({ id: p.id, name: p.name });
const normRecipe = (r) => ({
  id: r.id,
  version: r.version,
  status: r.status,
  yieldQuantity: Number(r.yieldQuantity),
});

// ---------- formatação local (só exibição) ----------
const nf = new Intl.NumberFormat('pt-BR', { maximumFractionDigits: 4 });
const money4 = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL', minimumFractionDigits: 4, maximumFractionDigits: 4 });
const num = (v) => nf.format(Number(v));

function msgOf(e) {
  if (e instanceof ApiError) return (e.body && e.body.message) || e.message || 'Erro ao falar com o servidor.';
  return 'Não foi possível concluir a operação. Tente novamente.';
}

export async function render(container) {
  const state = { products: [], recipe: null, result: null };

  container.innerHTML = `
    <div class="page-header">
      <div>
        <h1>Produção</h1>
        <p class="subtitle">Simule uma produção para ver ingredientes, custo e preço sugerido.</p>
      </div>
    </div>
    <div class="state" style="text-align:left">
      <strong>Simular não altera o estoque.</strong> Nada é gravado: é só uma conta para você planejar.
    </div>

    <div class="card" style="padding:16px;margin-top:12px">
      <div class="sim-form">
        <div class="field">
          <label for="s-product">Produto</label>
          <select id="s-product"><option value="">Carregando…</option></select>
          <div class="hint" id="s-recipe-info"></div>
        </div>
        <div class="field">
          <label for="s-qty">Quantidade desejada (un)</label>
          <input id="s-qty" inputmode="decimal" autocomplete="off">
          <div class="field-error" id="e-desiredQuantity"></div>
        </div>
        <div class="field">
          <label for="s-add">Custos adicionais (R$)</label>
          <input id="s-add" inputmode="decimal" autocomplete="off" placeholder="0,00">
          <div class="field-error" id="e-additionalCosts"></div>
          <div class="hint">Embalagem, mão de obra etc., somados em um único valor.</div>
        </div>
        <div class="field">
          <label for="s-margin">Margem desejada (%)</label>
          <input id="s-margin" inputmode="decimal" autocomplete="off" placeholder="padrão do sistema">
          <div class="field-error" id="e-marginPercent"></div>
          <div class="hint" id="s-margin-hint">Em branco usa a margem-alvo do sistema. A margem usada aparece no resultado.</div>
        </div>
      </div>
      <div class="form-error" id="s-error"></div>
      <div style="display:flex;gap:8px;margin-top:12px;align-items:center;flex-wrap:wrap">
        <button class="btn btn-primary" id="s-run" disabled>Simular</button>
        <button class="btn" id="s-confirm" disabled title="Faça uma simulação para poder confirmar">Confirmar produção</button>
        <span class="hint">Confirmar baixa o estoque e grava a produção no histórico. Fica disponível depois de uma simulação atualizada.</span>
      </div>
    </div>
    <div id="s-result"></div>`;

  const $ = (sel) => container.querySelector(sel);
  const productEl = $('#s-product');
  const infoEl = $('#s-recipe-info');
  const qtyEl = $('#s-qty');
  const addEl = $('#s-add');
  const marginEl = $('#s-margin');
  const runBtn = $('#s-run');
  const confirmBtn = $('#s-confirm');
  const errEl = $('#s-error');
  const resultEl = $('#s-result');

  function clearErrors() {
    errEl.textContent = '';
    container.querySelectorAll('[id^="e-"]').forEach((el) => { el.textContent = ''; });
  }

  function markStale() {
    if (state.result) {
      confirmBtn.disabled = true;
      resultEl.classList.add('stale');
      errEl.textContent = 'Os dados mudaram. Clique em Simular para atualizar o resultado.';
    }
  }

  // ---------- carregamento ----------
  async function loadProducts() {
    try {
      state.products = (await api('GET', '/api/products?active=true')).map(normProduct);
      productEl.innerHTML = '<option value="">Selecione um produto…</option>' +
        state.products.map((p) => `<option value="${p.id}">${esc(p.name)}</option>`).join('');
      if (!state.products.length) {
        infoEl.textContent = 'Nenhum produto ativo. Cadastre um produto e sua receita primeiro.';
      }
    } catch (e) {
      productEl.innerHTML = '<option value="">Erro ao carregar</option>';
      toast(msgOf(e), 'error');
    }
  }

  async function loadRecipe(productId) {
    state.recipe = null;
    runBtn.disabled = true;
    infoEl.textContent = '';
    if (!productId) return;
    infoEl.textContent = 'Carregando receita…';
    try {
      const list = (await api('GET', `/api/products/${productId}/recipes`)).map(normRecipe);
      const active = list.find((r) => r.status === 'ACTIVE');
      if (!active) {
        infoEl.innerHTML = 'Este produto não tem receita ativa. Cadastre uma em <a href="#/produtos">Produtos</a>.';
        return;
      }
      state.recipe = active;
      infoEl.textContent = `Receita ativa: versão ${active.version}, rende ${num(active.yieldQuantity)} un.`;
      runBtn.disabled = false;
    } catch (e) {
      infoEl.textContent = '';
      toast(msgOf(e), 'error');
    }
  }

  // margem-alvo padrão (Configurações): só informativa; o servidor é quem aplica
  async function loadDefaultMargin() {
    try {
      const s = await api('GET', '/api/settings');
      const m = Number(s.targetMarginPercent);
      marginEl.placeholder = `padrão: ${num(m)}%`;
      $('#s-margin-hint').innerHTML = `Em branco usa a margem-alvo do sistema (<strong>${num(m)}%</strong>, alterável em <a href="#/configuracoes">Configurações</a>). A margem usada aparece no resultado.`;
    } catch (e) {
      // sem a dica a tela continua funcionando
    }
  }

  // ---------- simulação ----------
  async function simulate() {
    clearErrors();
    resultEl.classList.remove('stale');
    confirmBtn.disabled = true;

    const qty = parseDecimal(qtyEl.value);
    const add = parseDecimal(addEl.value);
    const margin = parseDecimal(marginEl.value);
    let invalid = false;
    if (qty == null || Number.isNaN(qty) || qty <= 0) {
      $('#e-desiredQuantity').textContent = 'Informe uma quantidade maior que zero.';
      invalid = true;
    }
    if (Number.isNaN(add)) { $('#e-additionalCosts').textContent = 'Valor inválido.'; invalid = true; }
    if (Number.isNaN(margin)) { $('#e-marginPercent').textContent = 'Valor inválido.'; invalid = true; }
    if (invalid || !state.recipe) return;

    runBtn.disabled = true;
    runBtn.textContent = 'Simulando…';
    resultEl.innerHTML = '<div class="state">Calculando…</div>';
    try {
      state.result = await api('POST', '/api/production-simulations', {
        recipeId: state.recipe.id,
        desiredQuantity: qty,
        additionalCosts: add ?? 0,
        includeSuggestedPrice: true,
        marginPercent: margin,
      });
      renderResult(state.result);
      confirmBtn.disabled = false;
      confirmBtn.title = '';
    } catch (e) {
      state.result = null;
      resultEl.innerHTML = '';
      errEl.textContent = msgOf(e);
      const fe = (e instanceof ApiError && e.body && e.body.fieldErrors) || {};
      for (const [field, message] of Object.entries(fe)) {
        const target = container.querySelector(`#e-${field}`);
        if (target) target.textContent = message;
      }
    } finally {
      runBtn.disabled = !state.recipe;
      runBtn.textContent = 'Simular';
    }
  }

  function renderResult(r) {
    const warnings = r.warnings || [];
    resultEl.innerHTML = `
      <div class="section-title">Resumo</div>
      <div class="sim-grid">
        <div class="sim-kpi"><span>Produto</span><strong>${esc(r.product)}</strong></div>
        <div class="sim-kpi"><span>Receita</span><strong>versão ${r.recipeVersion}${r.recipeStatus === 'ARCHIVED' ? ' (arquivada)' : ''}</strong></div>
        <div class="sim-kpi"><span>Rendimento original</span><strong>${num(r.recipeYield)} un</strong></div>
        <div class="sim-kpi"><span>Fator de escala</span><strong>${num(r.scaleFactor)}×</strong></div>
        <div class="sim-kpi"><span>Quantidade desejada</span><strong>${num(r.desiredQuantity)} un</strong></div>
        <div class="sim-kpi"><span>Peso estimado</span><strong>${r.estimatedWeight == null ? 'não informado' : formatQuantity(r.estimatedWeight, 'G')}</strong></div>
      </div>

      ${warnings.length ? `
        <div class="section-title">Avisos</div>
        ${warnings.map((w) => `<div class="sim-warn"><span class="badge badge-warn">Atenção</span> ${esc(w.message)}</div>`).join('')}` : ''}

      <div class="section-title">Ingredientes</div>
      <div class="card">
        <table>
          <thead><tr>
            <th>Ingrediente</th><th class="num">Necessário</th><th class="num">Disponível</th>
            <th class="num">Custo unitário</th><th class="num">Custo</th><th>Estoque</th>
          </tr></thead>
          <tbody>
            ${r.ingredients.map((i) => `
              <tr class="${i.active ? '' : 'row-inactive'}">
                <td>${esc(i.ingredient)}${i.active ? '' : ' <span class="badge badge-off">Inativo</span>'}</td>
                <td class="num">${formatQuantity(i.requiredQuantity, i.baseUnit)}</td>
                <td class="num">${formatQuantity(i.availableQuantity, i.baseUnit)}</td>
                <td class="num">${Number(i.unitCost) > 0 ? formatCostPerUnit(i.unitCost, i.baseUnit) : '—'}</td>
                <td class="num">${formatCurrency(i.estimatedCost)}</td>
                <td>${i.sufficient
                  ? '<span class="badge badge-ok">Suficiente</span>'
                  : `<span class="badge badge-bad">Faltam ${formatQuantity(i.shortfall, i.baseUnit)}</span>`}</td>
              </tr>`).join('')}
          </tbody>
        </table>
      </div>
      <p class="hint">${r.stockSufficient
        ? 'Há estoque suficiente de todos os ingredientes.'
        : 'Há ingredientes em falta. Registre uma compra em Compras antes de produzir.'}</p>

      <div class="section-title">Resultado</div>
      <div class="sim-grid">
        <div class="sim-kpi"><span>Custo direto (ingredientes)</span><strong>${formatCurrency(r.directCost)}</strong></div>
        <div class="sim-kpi"><span>Custos adicionais</span><strong>${formatCurrency(r.additionalCosts)}</strong></div>
        <div class="sim-kpi"><span>Custo total</span><strong>${formatCurrency(r.estimatedTotalCost)}</strong></div>
        <div class="sim-kpi"><span>Custo por unidade</span><strong>${money4.format(Number(r.estimatedUnitCost))}</strong></div>
        <div class="sim-kpi"><span>Margem-alvo</span><strong>${r.marginPercent == null ? '—' : num(r.marginPercent) + '%'}</strong></div>
        <div class="sim-kpi"><span>Preço sugerido por unidade</span><strong>${r.suggestedUnitPrice == null ? '—' : formatCurrency(r.suggestedUnitPrice)}</strong></div>
      </div>
      <p class="hint">A margem é calculada sobre o preço de venda. O preço sugerido é arredondado para cima, ao centavo.</p>`;
  }

  // ---------- eventos ----------
  productEl.onchange = () => { markStale(); loadRecipe(productEl.value); };
  [qtyEl, addEl, marginEl].forEach((el) => el.addEventListener('input', markStale));
  runBtn.onclick = simulate;
  confirmBtn.onclick = () => {
    if (state.result && !confirmBtn.disabled) openConfirmProduction(state.result);
  };
  [qtyEl, addEl, marginEl].forEach((el) => el.addEventListener('keydown', (ev) => {
    if (ev.key === 'Enter' && !runBtn.disabled) simulate();
  }));

  await Promise.all([loadProducts(), loadDefaultMargin()]);
}