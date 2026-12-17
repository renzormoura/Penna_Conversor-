// Desenha os gráficos do Dashboard com os dados calculados no servidor (DashboardServico.java).
(function () {
  const D = JSON.parse(document.getElementById("dados-graficos").textContent);
  const VERDE = "#0f766e", VERDE_CLARO = "#99d5cc", LARANJA = "#f59e0b", VERMELHO = "#dc2626", ROSA = "#db2777", AZUL = "#2563eb";

  Chart.defaults.font.family = getComputedStyle(document.body).fontFamily;
  Chart.defaults.plugins.legend.labels.boxWidth = 12;
  Chart.defaults.maintainAspectRatio = false;

  const soma = (lista) => lista.reduce((a, b) => a + (b ? Math.abs(b) : 0), 0);

  function grafico(id, config, valores, nota) {
    const canvas = document.getElementById(id);
    if (nota) document.getElementById(id + "-nota").textContent = nota;
    if (!soma(valores)) {
      canvas.parentElement.classList.add("d-none");
      document.getElementById(id + "-vazio").classList.remove("d-none");
      return;
    }
    new Chart(canvas, config);
  }

  const barras = (labels, datasets, extra = {}) => ({
    type: "bar",
    data: { labels, datasets },
    options: { scales: { y: { beginAtZero: true, ticks: { precision: 0 } } }, ...extra },
  });
  const barrasDeitadas = (g, cor) => barras(g.labels, [{ label: "Quantidade", data: g.valores, backgroundColor: cor }],
    { indexAxis: "y", plugins: { legend: { display: false } }, scales: { x: { beginAtZero: true, ticks: { precision: 0 } } } });
  const rosca = (g) => ({
    type: "doughnut",
    data: { labels: g.labels, datasets: [{ data: g.valores, backgroundColor: g.cores }] },
    options: { plugins: { legend: { position: "right" } } },
  });
  const notaSemDados = (n, total, oque) => (n ? `${n} de ${total} sem ${oque} no cadastro.` : "");

  // --- Evolução no tempo ---
  const e = D.entradasMes;
  grafico("g-entradas", barras(e.labels, [
    { label: "Período escolhido", data: e.atual, backgroundColor: VERDE },
    { label: "Ano anterior", data: e.anterior, backgroundColor: VERDE_CLARO },
  ]), e.atual.concat(e.anterior));

  const es = D.entradasSaidas;
  grafico("g-entradas-saidas", barras(es.labels, [
    { label: "Entradas", data: es.entradas, backgroundColor: LARANJA },
    { label: "Saídas", data: es.saidas, backgroundColor: VERDE },
  ]), es.entradas.concat(es.saidas));

  const ft = D.filaTempo;
  grafico("g-fila-tempo", {
    type: "line",
    data: { labels: ft.labels, datasets: [{ label: "Pessoas na fila", data: ft.valores, borderColor: VERDE, backgroundColor: VERDE, tension: 0.2 }] },
    options: { plugins: { legend: { display: false } }, scales: { y: { beginAtZero: true, ticks: { precision: 0 } } } },
  }, ft.valores, ft.valores.length === 1 ? "Só há o retrato de hoje: a linha aparece conforme os dias passam." : "");

  const em = D.esperaMes;
  grafico("g-espera-mes", {
    type: "line",
    data: { labels: em.labels, datasets: [{ label: "Dias", data: em.valores, borderColor: AZUL, backgroundColor: AZUL, spanGaps: true, tension: 0.2 }] },
    options: { plugins: { legend: { display: false } }, scales: { y: { beginAtZero: true } } },
  }, em.valores);

  // --- Fila agora ---
  grafico("g-fila-tratamento", rosca(D.filaTratamento), D.filaTratamento.valores);
  grafico("g-fila-prioridade", rosca(D.filaPrioridade), D.filaPrioridade.valores);
  const fe = D.faixasEspera;
  grafico("g-faixas-espera", barras(fe.labels, [{
    label: "Pessoas", data: fe.valores,
    backgroundColor: [VERDE, VERDE, LARANJA, VERMELHO, VERMELHO, VERMELHO],
  }], { plugins: { legend: { display: false } } }), fe.valores);

  // --- Agenda ---
  grafico("g-dia-semana", barras(D.diaSemana.labels, [{ label: "Atendimentos", data: D.diaSemana.valores, backgroundColor: VERDE }],
    { plugins: { legend: { display: false } } }), D.diaSemana.valores);
  grafico("g-comparecimento", barras(D.comparecimento.labels, [{ label: "%", data: D.comparecimento.valores, backgroundColor: VERDE }],
    { plugins: { legend: { display: false } }, scales: { y: { beginAtZero: true, max: 100 } } }), D.comparecimento.valores);

  // --- Perfil ---
  const p = D.piramide;
  grafico("g-piramide", barras(p.labels, [
    { label: "Mulheres", data: p.mulheres, backgroundColor: ROSA },
    { label: "Homens", data: p.homens, backgroundColor: AZUL },
  ], {
    indexAxis: "y",
    scales: { x: { stacked: true, ticks: { callback: (v) => Math.abs(v), precision: 0 } }, y: { stacked: true } },
    plugins: { tooltip: { callbacks: { label: (c) => `${c.dataset.label}: ${Math.abs(c.raw)}` } } },
  }), p.mulheres.concat(p.homens), notaSemDados(p.semDados, p.total, "data de nascimento ou sexo"));

  grafico("g-diagnosticos", barrasDeitadas(D.diagnosticos, VERDE), D.diagnosticos.valores);
  const b = D.bairros;
  grafico("g-bairros", barrasDeitadas(b, VERDE), b.valores, b.semDados ? `${b.semDados} paciente(s) sem bairro no cadastro.` : "");
  const u = D.unidades;
  grafico("g-unidades", barrasDeitadas(u, VERDE), u.valores, u.semDados ? `${u.semDados} encaminhamento(s) sem unidade de origem.` : "");

  // --- Resultados ---
  grafico("g-motivos", barrasDeitadas(D.motivosSaida, LARANJA), D.motivosSaida.valores);

  // Botão "baixar imagem" (fundo branco para ficar bom em documentos)
  window.fvBaixarGrafico = function (id, titulo) {
    const origem = document.getElementById(id);
    const tela = document.createElement("canvas");
    tela.width = origem.width; tela.height = origem.height;
    const ctx = tela.getContext("2d");
    ctx.fillStyle = "#fff"; ctx.fillRect(0, 0, tela.width, tela.height);
    ctx.drawImage(origem, 0, 0);
    const link = document.createElement("a");
    link.download = titulo.normalize("NFD").replace(/[̀-ͯ]/g, "").replace(/[^\w]+/g, "-").toLowerCase() + ".png";
    link.href = tela.toDataURL("image/png");
    link.click();
  };
})();
