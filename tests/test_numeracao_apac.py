"""Numeração das APAC: lista de números, tipo, distribuição pelas linhas e controle dos usados. Só dados inventados."""
from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

import pandas as pd

from penna.numeracao import Controle, distribuir, ler_texto, tipo_da_numeracao, tipo_do_procedimento
from penna.numeracao.arquivos import salvar_lista, salvar_planilha_numerada

OCI = "0901010014"          # grupo 09: OCI
COMUM = "0304020036"        # procedimento comum de alta complexidade
IMAGEM = "0205010032"       # atributos 053 e 065: série 7 ou 9, o faturamento digita


def numero(quinto: str, sequencia: int, ano: str = "26", uf: str = "35") -> str:
    """Número inventado com o dígito verificador certo (12 dígitos como inteiro, módulo 11, 10 vira 0)."""
    base = f"{uf}{ano}{quinto}{sequencia:07d}"
    return base + str((int(base) % 11) % 10)


def planilha(*procedimentos: str, numeros: tuple = ()) -> pd.DataFrame:
    n = len(procedimentos)
    return pd.DataFrame({
        "Numero_Apac": list(numeros) + [""] * (n - len(numeros)),
        "Cod_Procedimento": list(procedimentos),
        "Cpf_Paciente": [f"{i:011d}" for i in range(1, n + 1)],
        "Cns_Paciente": [""] * n,
        "Inicio_Validade": ["20260601"] * n,
    })


def controle_vazio() -> Controle:
    return Controle(Path(tempfile.mkdtemp()) / "usados.json")


class TestLista(unittest.TestCase):
    def test_le_um_numero_por_linha_e_ignora_o_resto(self):
        texto = "\n".join([numero("2", 1), "", "# comentário", "12345", "Cabeçalho qualquer", numero("7", 1), numero("2", 1)])
        lista = ler_texto(texto)
        self.assertEqual(len(lista), 2)
        self.assertEqual(lista.invalidas, 1)
        self.assertEqual(lista.repetidos, 1)
        self.assertEqual(lista.contagem(), {"comum": 1, "oci": 1})

    def test_digito_verificador_errado_e_ignorado(self):
        certo = numero("7", 3)
        errado = certo[:-1] + str((int(certo[-1]) + 1) % 10)
        lista = ler_texto("\n".join([certo, errado]))
        self.assertEqual(lista.numeros, [certo])
        self.assertEqual(lista.dv_errado, 1)

    def test_avisa_de_ano_e_estado_misturados(self):
        lista = ler_texto("\n".join([numero("2", 1), numero("2", 2, ano="27"), numero("2", 3, uf="31")]))
        self.assertTrue(any("anos diferentes" in a for a in lista.avisos))
        self.assertTrue(any("mais de um estado" in a for a in lista.avisos))

    def test_tipo_pelo_quinto_digito(self):
        casos = {"2": "comum", "6": "cirurgia", "7": "oci", "9": "creditos", "8": "extra", "0": "parcela", "1": "aih", "5": "aih_cirurgia", "3": "desconhecido"}
        for quinto, tipo in casos.items():
            self.assertEqual(tipo_da_numeracao(numero(quinto, 5)), tipo, quinto)
        self.assertEqual(tipo_da_numeracao("123"), "desconhecido")


def arquivo_da_secretaria(titulo: str, mes: str, numeros: list) -> str:
    """Texto no formato que a Secretaria entrega (cabeçalho, município, quatro números por linha), com números inventados."""
    cab = f'"Distribuição de {titulo} (Competência: {mes} - Quantidade: {len(numeros)})"\nMunicípio: Cidade Inventada(0000000)"\n\n'
    linhas = []
    for i in range(0, len(numeros), 4):
        grupo = " | ".join(f"{n[:12]}-{n[12]}" for n in numeros[i:i + 4])
        linhas.append(f'"{grupo}"' if len(numeros[i:i + 4]) == 4 else f'"{grupo} | ')
    return cab + "\n".join(linhas) + "\n"


class TestFormatoDaSecretaria(unittest.TestCase):
    def test_le_cabecalho_numeros_com_hifen_e_ultima_linha_incompleta(self):
        numeros = [numero("7", i) for i in range(1, 11)]
        lista = ler_texto(arquivo_da_secretaria("APAC OCI", "02/2026", numeros), "oci.txt")
        self.assertEqual(lista.numeros, numeros)
        info = lista.arquivos[0]
        self.assertEqual((info.titulo, info.competencia, info.declarada, info.lidos), ("APAC OCI", "202602", 10, 10))
        self.assertEqual(lista.avisos, [])

    def test_quantidade_diferente_e_tipo_trocado_avisam(self):
        numeros = [numero("2", i) for i in range(1, 5)]
        texto = arquivo_da_secretaria("APAC OCI", "02/2026", numeros).replace("Quantidade: 4", "Quantidade: 9")
        avisos = " ".join(ler_texto(texto).avisos)
        self.assertIn("cabeçalho diz 9", avisos)
        self.assertIn("não são de APAC OCI", avisos)

    def test_arquivo_ja_utilizado_pelo_nome_nao_e_distribuido(self):
        from penna.numeracao import ler_arquivo

        pasta = Path(tempfile.mkdtemp())
        usado = pasta / "APAC OCI - 02 - 2026 - JA UTILIZADA.txt"
        livre = pasta / "APAC Comum - 02 - 2026.txt"
        usado.write_text(arquivo_da_secretaria("APAC OCI", "02/2026", [numero("7", 1), numero("7", 2)]), encoding="utf-8")
        livre.write_text(arquivo_da_secretaria("APAC Comum", "02/2026", [numero("2", 1), numero("2", 2)]), encoding="utf-8")
        lista = ler_arquivo(usado).juntar(ler_arquivo(livre))
        self.assertEqual(len(lista), 4)
        self.assertEqual(lista.ja_utilizados, {numero("7", 1), numero("7", 2)})
        self.assertEqual(lista.contagem(), {"comum": 2})
        d = distribuir(planilha(OCI, COMUM), lista, controle_vazio())
        self.assertEqual(d.faltaram, {"oci": [2]})                       # os OCI estão todos usados
        self.assertEqual(d.df["Numero_Apac"].tolist(), ["", numero("2", 1)])
        self.assertEqual(d.sobras, [numero("2", 2)])
        self.assertEqual(sorted(d.usados), sorted([numero("7", 1), numero("7", 2), numero("2", 1)]))

    def test_avisa_quando_os_numeros_sao_de_outro_mes_que_a_planilha(self):
        lista = ler_texto(arquivo_da_secretaria("APAC OCI", "02/2026", [numero("7", 1)]))
        d = distribuir(planilha(OCI), lista, controle_vazio(), competencia="202606")
        self.assertTrue(any("02/2026" in a and "06/2026" in a for a in d.avisos))
        self.assertEqual(d.df["Numero_Apac"].tolist(), [numero("7", 1)])      # só avisa, continua distribuindo
        igual = distribuir(planilha(OCI), lista, controle_vazio(), competencia="202602")
        self.assertFalse(any("planilha é de" in a for a in igual.avisos))
        sem = distribuir(planilha(OCI), lista, controle_vazio())
        self.assertFalse(any("planilha é de" in a for a in sem.avisos))

    def test_aih_de_outro_mes_nao_gera_aviso_porque_nunca_e_distribuida(self):
        lista = ler_texto(arquivo_da_secretaria("AIH Eletiva", "04/2026", [numero("5", 1)]))
        d = distribuir(planilha(OCI), lista, controle_vazio(), competencia="202606")
        self.assertFalse(any("planilha é de" in a for a in d.avisos))

    def test_varios_arquivos_se_juntam_sem_repetir(self):
        a = ler_texto(arquivo_da_secretaria("APAC Comum", "02/2026", [numero("2", 1), numero("2", 2)]))
        b = ler_texto(arquivo_da_secretaria("APAC Comum", "03/2026", [numero("2", 2), numero("2", 3)]))
        junta = a.juntar(b)
        self.assertEqual(junta.numeros, [numero("2", 1), numero("2", 2), numero("2", 3)])
        self.assertEqual(junta.repetidos, 1)
        self.assertTrue(any("competências diferentes" in x for x in junta.avisos))


class TestTipoDoProcedimento(unittest.TestCase):
    def test_oci_comum_e_os_que_dependem_do_faturamento(self):
        self.assertEqual(tipo_do_procedimento(OCI), "oci")
        self.assertEqual(tipo_do_procedimento(COMUM), "comum")
        self.assertEqual(tipo_do_procedimento("03.04.02.003-6"), "comum")
        self.assertIsNone(tipo_do_procedimento(IMAGEM))       # 7 ou 9: não escolhe sozinho
        self.assertIsNone(tipo_do_procedimento(""))
        self.assertIsNone(tipo_do_procedimento("123"))


class TestDistribuicao(unittest.TestCase):
    def test_primeiro_o_tipo_depois_a_ordem_das_linhas(self):
        lista = ler_texto("\n".join([numero("7", 1), numero("2", 1), numero("7", 2), numero("2", 2)]))
        d = distribuir(planilha(COMUM, OCI, OCI, COMUM), lista, controle_vazio())
        self.assertEqual(d.df["Numero_Apac"].tolist(), [numero("2", 1), numero("7", 1), numero("7", 2), numero("2", 2)])
        self.assertTrue(d.completa)
        self.assertEqual(sorted(d.novos), [2, 3, 4, 5])           # linhas do Excel (cabeçalho é a linha 1)
        self.assertEqual(d.sobras, [])

    def test_o_original_nao_muda(self):
        original = planilha(OCI)
        distribuir(original, ler_texto(numero("7", 1)), controle_vazio())
        self.assertEqual(original["Numero_Apac"].tolist(), [""])

    def test_numero_digitado_e_mantido_e_nao_e_dado_a_outra_linha(self):
        digitado = numero("7", 1)
        lista = ler_texto("\n".join([digitado, numero("7", 2)]))
        d = distribuir(planilha(OCI, OCI, numeros=(digitado,)), lista, controle_vazio())
        self.assertEqual(d.df["Numero_Apac"].tolist(), [digitado, numero("7", 2)])
        self.assertEqual(d.digitados, [2])

    def test_numero_digitado_fora_da_lista_so_avisa(self):
        d = distribuir(planilha(OCI, numeros=(numero("7", 9),)), ler_texto(numero("7", 1)), controle_vazio())
        self.assertTrue(any("não estão na lista" in a for a in d.avisos))
        self.assertEqual(d.df["Numero_Apac"].tolist(), [numero("7", 9)])

    def test_procedimento_sem_tipo_definido_fica_sem_numero(self):
        d = distribuir(planilha(IMAGEM, OCI), ler_texto("\n".join([numero("7", 1), numero("9", 1)])), controle_vazio())
        self.assertEqual(d.df["Numero_Apac"].tolist(), ["", numero("7", 1)])
        self.assertEqual(d.sem_tipo, [2])
        self.assertFalse(d.completa)
        self.assertEqual(d.sobras, [numero("9", 1)])              # série 9 nunca é entregue sozinha

    def test_faltou_numero_do_tipo(self):
        d = distribuir(planilha(OCI, OCI, OCI), ler_texto(numero("7", 1)), controle_vazio())
        self.assertEqual(d.faltaram, {"oci": [3, 4]})
        self.assertEqual(d.df["Numero_Apac"].tolist(), [numero("7", 1), "", ""])
        self.assertFalse(d.completa)

    def test_numeros_usados_antes_nao_voltam_e_a_mesma_linha_reaproveita(self):
        controle = controle_vazio()
        lista = ler_texto("\n".join([numero("7", 1), numero("7", 2), numero("7", 3)]))
        primeira = distribuir(planilha(OCI, OCI), lista, controle)
        self.assertEqual(primeira.df["Numero_Apac"].tolist(), [numero("7", 1), numero("7", 2)])
        self.assertEqual(controle.usados, {})                      # conferir não gasta número
        controle.registrar(primeira.chaves)
        de_novo = distribuir(planilha(OCI, OCI), lista, controle)
        self.assertEqual(de_novo.df["Numero_Apac"].tolist(), [numero("7", 1), numero("7", 2)])
        self.assertEqual(de_novo.reaproveitados, [2, 3])
        outra = distribuir(planilha(OCI, OCI, OCI), lista, controle)
        self.assertEqual(outra.df["Numero_Apac"].tolist()[:2], [numero("7", 1), numero("7", 2)])
        self.assertEqual(outra.df["Numero_Apac"].tolist()[2], numero("7", 3))

    def test_outra_apac_nao_herda_numero_usado(self):
        controle = controle_vazio()
        lista = ler_texto("\n".join([numero("7", 1), numero("7", 2)]))
        controle.registrar(distribuir(planilha(OCI), lista, controle).chaves)
        diferente = planilha(OCI)
        diferente["Cpf_Paciente"] = ["99999999999"]
        d = distribuir(diferente, lista, controle)
        self.assertEqual(d.df["Numero_Apac"].tolist(), [numero("7", 2)])

    def test_sobras_e_usados(self):
        controle = controle_vazio()
        lista = ler_texto("\n".join([numero("7", 1), numero("7", 2), numero("2", 1)]))
        d = distribuir(planilha(OCI), lista, controle)
        self.assertEqual(d.usados, [numero("7", 1)])
        self.assertEqual(d.sobras, [numero("7", 2), numero("2", 1)])

    def test_controle_grava_e_le_o_arquivo(self):
        caminho = Path(tempfile.mkdtemp()) / "c.json"
        Controle(caminho).registrar({numero("7", 1): "abc"})
        self.assertEqual(Controle(caminho).numero_da_chave("abc"), numero("7", 1))
        self.assertNotIn("Cpf", caminho.read_text(encoding="utf-8"))


class TestArquivos(unittest.TestCase):
    def test_lista_gravada_no_mesmo_formato_que_o_programa_le(self):
        destino = Path(tempfile.mkdtemp()) / "sobras.txt"
        self.assertEqual(salvar_lista([numero("7", 1), numero("7", 2)], destino), 2)
        self.assertEqual(ler_texto(destino.read_text(encoding="utf-8")).numeros, [numero("7", 1), numero("7", 2)])

    def test_planilha_numerada_so_muda_a_coluna_dos_numeros(self):
        from openpyxl import Workbook, load_workbook

        pasta = Path(tempfile.mkdtemp())
        origem = pasta / "p.xlsx"
        livro = Workbook()
        folha = livro.active
        folha.append(["Numero_Apac", "Cod_Procedimento", "Cpf_Paciente", "Cns_Paciente", "Inicio_Validade", "Observacao"])
        folha.append(["", OCI, "00000000001", "", "20260601", "mantida"])
        livro.save(origem)
        from penna.layout import carregar_planilha

        d = distribuir(carregar_planilha(origem), ler_texto(numero("7", 1)), controle_vazio())
        destino = salvar_planilha_numerada(origem, d, pasta / "p_numerado.xlsx")
        folha2 = load_workbook(destino).active
        self.assertEqual(str(folha2["A2"].value), numero("7", 1))
        self.assertEqual(folha2["F2"].value, "mantida")
        self.assertIsNone(load_workbook(origem).active["A2"].value)      # o original não mudou


class TestEntradaNaValidacao(unittest.TestCase):
    def test_validar_arquivo_distribui_antes_de_validar(self):
        from penna.services import validation

        pasta = Path(tempfile.mkdtemp())
        origem = pasta / "p.xlsx"
        planilha(OCI).to_excel(origem, index=False)
        sem = validation.validar_arquivo(origem, "", lambda *_: None)
        com = validation.validar_arquivo(origem, "", lambda *_: None, ler_texto(numero("7", 1)))
        cod_sem = {o.cod for o in sem.ocorrencias if o.tipo == "ERR"}
        cod_com = {o.cod for o in com.ocorrencias if o.tipo == "ERR"}
        self.assertIn("000005", cod_sem)                          # sem número a planilha era reprovada
        self.assertNotIn("000005", cod_com)
        self.assertEqual(com.df["Numero_Apac"].tolist(), [numero("7", 1)])
        self.assertIsNone(sem.distribuicao)


if __name__ == "__main__":
    unittest.main()
