// Campos de código com busca: <input data-busca="cid"> sugere enquanto se digita e mostra o nome do código embaixo.
(function () {
  const valor = (campo) => (campo ? campo.value : "");
  const limpar = (v) => v.replace(/[.\s]/g, "").toUpperCase();

  function ligar(campo) {
    const form = campo.form, tabela = campo.dataset.busca;
    const irmao = (nome) => form && form.elements[nome];
    const lista = document.createElement("datalist");
    lista.id = "busca-" + (campo.id || campo.name);
    const nome = document.createElement("div");
    nome.className = "form-text text-truncate";
    campo.after(lista, nome);
    campo.setAttribute("list", lista.id);
    campo.autocomplete = "off";
    let espera, pedido = 0;

    async function buscar(q) {
      const n = ++pedido;
      const p = new URLSearchParams({ tabela, q });
      if (campo.dataset.regra !== undefined) p.set("procedimento", valor(irmao("procedimento")));
      if (tabela === "profissional" || tabela === "equipe") p.set("cnes", valor(irmao("cnes")));
      const mes = valor(irmao("dia")).slice(0, 7) || valor(irmao("competencia")) || campo.dataset.mes || "";
      if (mes) p.set("mes", mes);
      const r = await fetch("/atendimento/bpa/buscar?" + p);
      return r.ok && n === pedido ? r.json() : null;
    }
    async function mostrarNome() {
      nome.textContent = "";
      const q = limpar(campo.value);
      if (!q) return;
      const achados = await buscar(q);
      const certo = achados && achados.find((a) => a.codigo === q || a.codigo.startsWith(q) && tabela === "municipio" && q.length === 6);
      nome.textContent = certo ? certo.nome : "";
      nome.title = nome.textContent;
    }
    campo.addEventListener("input", () => {
      clearTimeout(espera);
      espera = setTimeout(async () => {
        const achados = await buscar(campo.value);
        if (!achados) return;
        lista.replaceChildren(...achados.map((a) => {
          const o = document.createElement("option");
          o.value = a.codigo;
          o.label = a.codigo + " · " + a.nome;
          o.textContent = a.nome;
          return o;
        }));
      }, 200);
    });
    campo.addEventListener("focus", () => { if (!lista.children.length && !campo.value) campo.dispatchEvent(new Event("input")); });
    campo.addEventListener("change", mostrarNome);
    campo.addEventListener("bpa:nome", mostrarNome);
    mostrarNome();
  }

  document.querySelectorAll("[data-busca]").forEach(ligar);

  // o CEP diz o município
  document.querySelectorAll("[data-cep-para]").forEach((cep) => cep.addEventListener("change", async () => {
    const alvo = document.getElementById(cep.dataset.cepPara), n = cep.value.replace(/\D/g, "");
    if (!alvo || n.length !== 8) return;
    const r = await fetch("/atendimento/bpa/buscar?" + new URLSearchParams({ tabela: "cep", q: n }));
    const achados = r.ok ? await r.json() : [];
    if (achados.length) { alvo.value = achados[0].codigo; alvo.dispatchEvent(new Event("bpa:nome")); }
  }));
})();
