# Inventário dos testes do Python (destino no Java)

Gerado por `python -m paridade.inventario` (não edite à mão: o destino muda na tabela `DESTINOS` do script).

Total: **900 testes** em 61 arquivos.

| Destino | Testes |
|---|---|
| não migra | 292 |
| penna-nucleo | 299 |
| penna-web | 242 |
| revisar | 67 |

`revisar` = o destino depende de uma decisão do responsável (ver a observação).

## Por arquivo

| Arquivo | Testes | Destino | Observação |
|---|---|---|---|
| `tests/test_arquitetura.py` | 3 | penna-nucleo | vira teste ArchUnit (F1) |
| `tests/test_bases_sia.py` | 12 | penna-nucleo | leitura das bases SIA (F2) |
| `tests/test_bases_zbf_diretas.py` | 2 | penna-nucleo | leitura das bases .ZBF (F2) |
| `tests/test_caches_validacao.py` | 6 | penna-nucleo | caches da validação (F2) |
| `tests/test_competencia_escolhida.py` | 5 | penna-nucleo | competência escolhida (F2) |
| `tests/test_competencia_mes.py` | 15 | penna-nucleo | competência e extensão do TXT (F2) |
| `tests/test_config_seguro.py` | 14 | penna-nucleo | portão da configuração (F2) |
| `tests/test_correcoes_planilha_real.py` | 8 | penna-nucleo | leitura da planilha (F2) |
| `tests/test_dados_antigos.py` | 9 | revisar | lançamento de dados antigos: entra na web? |
| `tests/test_dashboard.py` | 37 | revisar | dashboards: a parte de cálculo migra se o painel da web usar; a do Master desktop não |
| `tests/test_datas_txt.py` | 5 | penna-nucleo | datas do TXT (F2) |
| `tests/test_exportacao_opcoes.py` | 4 | não migra | tela Tkinter |
| `tests/test_fichas.py` | 37 | penna-nucleo | fichas em PDF (F2, comparação de PDF 9.3) |
| `tests/test_golden_txt.py` | 4 | penna-nucleo | TXT byte a byte; também coberto pela paridade (paridade/esperado) |
| `tests/test_identificacao_apac.py` | 15 | penna-nucleo | CPF, CNS e raça (F2; vetores em paridade/esperado/vetores) |
| `tests/test_janela_master.py` | 14 | não migra | Master desktop |
| `tests/test_layout_estrutura.py` | 6 | penna-nucleo | estrutura do layout (F2) |
| `tests/test_master.py` | 52 | não migra | Master desktop e relé (Q-04); o perfil Master da web está em tests_ficha/test_resumo_master.py |
| `tests/test_motor_regras.py` | 7 | penna-nucleo | motor de validação (F2) |
| `tests/test_numeracao_apac.py` | 24 | penna-nucleo | numeração e dígito verificador (F2; vetores em paridade/esperado/vetores) |
| `tests/test_painel_master.py` | 15 | não migra | Master desktop |
| `tests/test_parse_caminho_rede.py` | 5 | não migra | arrastar arquivo na tela Tkinter |
| `tests/test_ponte_master.py` | 21 | não migra | Master desktop |
| `tests/test_prontuarios.py` | 16 | penna-nucleo | prontuário em PDF (F2, 9.3) |
| `tests/test_remessa.py` | 9 | penna-nucleo | remessa (F2) |
| `tests/test_remessa_golden.py` | 2 | penna-nucleo | comprovante e demonstrativo byte a byte; também na paridade |
| `tests/test_resumo.py` | 17 | penna-nucleo | resumo agregado sem dado de pessoa (F2) |
| `tests/test_saudacao.py` | 12 | não migra | Master desktop |
| `tests/test_secretaria.py` | 36 | não migra | relé da Secretaria retirado (Q-04) |
| `tests/test_secretaria_envio.py` | 33 | não migra | relé da Secretaria retirado (Q-04) |
| `tests/test_servicos.py` | 8 | penna-nucleo | casos de uso sem tela (F2) |
| `tests/test_sigtap_automatico.py` | 21 | revisar | parte é download do SIGTAP (migra), parte é o seletor da tela Tkinter (não migra) |
| `tests/test_sigtap_zip.py` | 7 | penna-nucleo | ZIP do SIGTAP (F2) |
| `tests/test_tarefas_ui.py` | 4 | não migra | tela Tkinter |
| `tests/test_ui_dashboard.py` | 25 | não migra | tela Tkinter |
| `tests/test_ui_master.py` | 35 | não migra | Master desktop |
| `tests/test_ui_secretaria.py` | 16 | não migra | tela Tkinter e relé (Q-04) |
| `tests/test_ui_widgets.py` | 9 | não migra | tela Tkinter |
| `tests/test_validador_exportacao.py` | 24 | penna-nucleo | validação antes do TXT (F2) |
| `tests/test_validador_regras.py` | 11 | penna-nucleo | regras e severidades (F2) |
| `tests/test_validador_sigtap.py` | 21 | penna-nucleo | regras SIGTAP (F2) |
| `tests/test_validador_texto_txt.py` | 8 | penna-nucleo | tamanho e cp1252 do TXT (F2) |
| `tests/test_versao_mes.py` | 13 | penna-nucleo | versão do cabeçalho por mês (F2) |
| `tests_ficha/test_acesso_e_dados.py` | 15 | penna-web | banco, auditoria e usuários (F3/F4, Testcontainers) |
| `tests_ficha/test_arquitetura_e_guarda.py` | 5 | não migra | guarda do código Python; no Java a arquitetura é ArchUnit (F1) |
| `tests_ficha/test_beta_main.py` | 6 | não migra | janela pywebview do Beta |
| `tests_ficha/test_catalogo.py` | 4 | penna-web | catálogo de OCI (F4) |
| `tests_ficha/test_cids.py` | 4 | penna-web | CIDs por procedimento (F4) |
| `tests_ficha/test_estoque_numeros.py` | 20 | penna-web | estoque de números com trava do PostgreSQL (F4) |
| `tests_ficha/test_fichas_e_lote.py` | 33 | penna-web | ficha, estados, permissões e TXT igual ao do Conversor (F4) |
| `tests_ficha/test_identificacao.py` | 5 | penna-web | identificação na ficha (F4) |
| `tests_ficha/test_importador.py` | 9 | penna-web | importação do Excel (F4) |
| `tests_ficha/test_importador_banco.py` | 20 | penna-web | importação da aba BANCO DE DADOS (F4) |
| `tests_ficha/test_importador_profissionais.py` | 12 | penna-web | importação de profissionais (F4) |
| `tests_ficha/test_pacientes.py` | 20 | penna-web | pacientes: normalização, validação e busca (F4) |
| `tests_ficha/test_painel.py` | 9 | penna-web | números da tela inicial (F4) |
| `tests_ficha/test_ponte_e_pagina.py` | 26 | penna-web | a ponte vira o contrato da API (9.4); o que é da janela pywebview não migra |
| `tests_ficha/test_programa_pagamento.py` | 12 | penna-web | programa de pagamento (F4) |
| `tests_ficha/test_resumo_master.py` | 14 | penna-web | perfil Master na web (F4) |
| `tests_ficha/test_web.py` | 21 | penna-web | sessão, segurança, upload e download (F5) |
| `tests_ficha/test_web_conversor.py` | 18 | penna-web | Conversor Excel pela web (F5) |

## Todos os testes

### `tests/test_arquitetura.py` (penna-nucleo)

- `TestDirecaoDasDependencias.test_imports_respeitam_as_camadas`
- `TestDirecaoDasDependencias.test_nucleo_nao_depende_de_tk_nem_de_pandas`
- `TestDirecaoDasDependencias.test_todo_pacote_esta_declarado`

### `tests/test_bases_sia.py` (penna-nucleo)

- `TestCacheEBusca.test_carregar_tabela_de_diretorio_com_cache`
- `TestCacheEBusca.test_preferencia_dbf_sobre_backup_zbf`
- `TestCacheEBusca.test_tabela_ausente_devolve_none`
- `TestFiltros.test_filtrar_por_competencia_pega_vigente`
- `TestFiltros.test_filtrar_por_competencia_sem_futuro`
- `TestFiltros.test_filtrar_por_faixa`
- `TestFiltros.test_habilitacoes_do_cnes`
- `TestIntegracaoBasesReais.test_bases_versionadas_do_projeto_carregam`
- `TestIntegracaoBasesReais.test_xupsha_do_projeto`
- `TestLeitorDbf.test_bytes_invalidos_devolvem_none`
- `TestLeitorDbf.test_le_dbf_sintetico`
- `TestLeitorDbf.test_le_zbf_sintetico`

### `tests/test_bases_zbf_diretas.py` (penna-nucleo)

- `TestZbfDiretoNaPasta.test_carrega_zbf_de_dir_local_sem_c_apac`
- `TestZbfDiretoNaPasta.test_ordem_dbf_depois_zbf_direto_depois_backup`

### `tests/test_caches_validacao.py` (penna-nucleo)

- `TestCacheDeCaminhosCandidatos.test_candidatos_priorizam_dbf_sobre_backup`
- `TestCacheDeCaminhosCandidatos.test_memoriza_e_invalida_quando_aparece_backup`
- `TestCargaUnicaDoSidCid.test_registros_injetados_geram_indice_sem_recarregar`: cids_registros informado (formato dos testes): nenhuma carga.
- `TestCargaUnicaDoSidCid.test_s_cid_e_carregado_uma_vez_para_toda_a_planilha`: 20 linhas com CID conhecido: era 20 cargas de S_CID, agora 1.
- `TestMemoDaNormalizacao.test_memo_preserva_resultado_e_reaproveita_objeto`
- `TestMemoDaNormalizacao.test_resolve_row_value_com_chaves_de_caso_misto`

### `tests/test_competencia_escolhida.py` (penna-nucleo)

- `TestCompetenciaEscolhida.test_aplicar_competencia_nao_altera_a_original`
- `TestCompetenciaEscolhida.test_automatico_usa_o_mes_da_planilha`
- `TestCompetenciaEscolhida.test_mes_escolhido_vale_mesmo_com_a_planilha_errada`
- `TestCompetenciaEscolhida.test_sem_df_le_a_planilha_do_disco`
- `TestCompetenciaEscolhida.test_txt_sai_no_mes_escolhido`

### `tests/test_competencia_mes.py` (penna-nucleo)

- `TestCabecalhoDoTxt.test_cabecalho_competencia_derivada_das_datas`
- `TestCabecalhoDoTxt.test_cabecalho_competencia_em_formato_data`
- `TestCabecalhoDoTxt.test_competencia_da_planilha_pega_o_mes_das_linhas`
- `TestCompetenciaDoFormulario.test_competencia_zerada_cai_nas_datas`
- `TestCompetenciaDoFormulario.test_data_de_autorizacao_tem_prioridade_sobre_a_validade`
- `TestCompetenciaDoFormulario.test_sem_coluna_analisa_as_datas_do_formulario`
- `TestCompetenciaDoFormulario.test_sem_nada_preserva_largura_do_layout`
- `TestCompetenciaDoFormulario.test_usa_coluna_competencia_em_qualquer_formato`
- `TestExtensaoDoMes.test_forca_extensao_do_mes_sobre_o_nome_escolhido`
- `TestExtensaoDoMes.test_nome_sugerido_no_dialogo_usa_extensao_do_mes`
- `TestExtensaoDoMes.test_sem_competencia_o_nome_fica_intacto`
- `TestExtensaoDoMes.test_sem_mes_nao_ha_extensao`
- `TestExtensaoDoMes.test_sigla_e_extensao_por_mes`
- `TestNormalizeCompetence.test_formatos_reconhecidos`
- `TestNormalizeCompetence.test_valores_sem_mes_identificavel_devolvem_vazio`

### `tests/test_config_seguro.py` (penna-nucleo)

- `TestFallbackSemIdentidadeReal.test_fallback_usa_placeholders`
- `TestGateDeConfig.test_ausente_bloqueia`
- `TestGateDeConfig.test_corrompido_bloqueia`
- `TestGateDeConfig.test_exemplo_versionado_passa`
- `TestGateDeConfig.test_exportar_txt_recusa_config_invalido`
- `TestGateDeConfig.test_placeholders_bloqueiam`
- `TestGravacaoAtomica.test_falha_no_replace_preserva_original_e_limpa_temporario`
- `TestGravacaoAtomica.test_gravacao_normal_usa_replace`
- `TestMergeComFabrica.test_config_parcial_completa_chave_a_chave`
- `TestMergeComFabrica.test_secao_com_tipo_errado_cai_na_fabrica`
- `TestMergeComFabrica.test_versao_por_mes_de_fabrica_sem_config`
- `TestSemCsvDeNumeracaoComDadosPessoais.test_exportar_txt_nao_grava_csv_com_nome_e_cpf`
- `TestSemEstadoGlobalNaImportacao.test_gerador_le_defaults_no_momento_do_uso`
- `TestSemEstadoGlobalNaImportacao.test_sem_constantes_de_modulo_com_o_config`

### `tests/test_correcoes_planilha_real.py` (penna-nucleo)

- `TestCpfSemZeroAEsquerda.test_demonstrativo_completa_e_formata`
- `TestCpfSemZeroAEsquerda.test_ficha_completa_e_formata`
- `TestCpfSemZeroAEsquerda.test_ficha_usa_o_cpf_completo`
- `TestCpfSemZeroAEsquerda.test_valor_que_nao_e_cpf_fica_como_esta`
- `TestLinhasEmBranco.test_linha_com_algum_dado_e_mantida`
- `TestLinhasEmBranco.test_linhas_totalmente_vazias_sao_ignoradas`
- `TestLinhasEmBranco.test_planilha_so_com_linhas_vazias_fica_vazia`
- `TestSituacaoDeRuaNoDemonstrativo.test_aparece_com_o_valor_da_planilha`

### `tests/test_dados_antigos.py` (revisar)

- `TestLancamento.test_arquivos_ruins_viram_mensagem`
- `TestLancamento.test_lanca_fecha_e_publica_para_o_setor_e_o_final`
- `TestLancamento.test_lancar_de_novo_um_mes_ja_fechado_pede_para_reabrir`
- `TestLancamento.test_ler_excel_e_txt`
- `TestLancamento.test_recusa_setor_desconhecido_e_mes_atual_ou_futuro`
- `TestLancamento.test_so_o_analista_lanca`
- `TestLancamento.test_varios_meses_de_uma_vez_e_um_erro_nao_para_os_outros`
- `TestLeituraDoTxt.test_arquivo_que_nao_e_apac`
- `TestLeituraDoTxt.test_le_competencia_procedimentos_e_so_o_necessario`

### `tests/test_dashboard.py` (revisar)

- `TestAnalise.test_faixas_na_ordem_natural_com_nao_detalhado_no_fim`
- `TestAnalise.test_municipios_maiores_outros_e_nao_detalhado`
- `TestAnalise.test_procedimentos_do_mais_volumoso_para_o_menor`
- `TestAnalise.test_sexo_com_rotulos_e_sem_zeros`
- `TestAnalise.test_totais_declarados_ou_somados`
- `TestAnalise.test_variacao`
- `TestDadosGerais.test_alimenta_o_painel_geral`
- `TestDadosGerais.test_cache_corrompido_ou_de_outro_cofre_e_ignorado`
- `TestDadosGerais.test_cache_e_cifrado_e_nova_versao_baixa_de_novo`
- `TestDadosGerais.test_chave_derivada_do_cofre_e_estavel_e_distinta_por_uso`
- `TestDadosGerais.test_envio_adulterado_fica_de_fora_com_aviso_e_o_resto_carrega`
- `TestDadosGerais.test_progresso_e_sem_conexao`
- `TestDadosGerais.test_resumos_por_setor_e_mes_e_aviso_dos_nao_fechados`
- `TestDadosGerais.test_segunda_leitura_usa_o_cache_e_nao_baixa_de_novo`
- `TestDadosGerais.test_so_os_ultimos_meses_entram`
- `TestFormatacao.test_competencia_e_codigo`
- `TestFormatacao.test_numeros_em_ptbr`
- `TestIndicadoresDoSetor.test_distribuicoes_e_nomes_dos_procedimentos`
- `TestIndicadoresDoSetor.test_kpis_com_variacao_sobre_o_mes_anterior`
- `TestIndicadoresDoSetor.test_painel_sem_data_ou_sem_linhas`
- `TestIndicadoresDoSetor.test_primeiro_mes_nao_tem_variacao`
- `TestIndicadoresDoSetor.test_serie_longa_fica_com_os_ultimos_doze_meses`
- `TestIndicadoresGerais.test_distribuicoes_juntam_os_setores_e_avisos_passam`
- `TestIndicadoresGerais.test_faixa_sem_detalhe_aparece_como_nd`
- `TestIndicadoresGerais.test_mes_anterior_so_considera_meses_ate_o_escolhido`
- `TestIndicadoresGerais.test_meses_disponiveis_do_mais_novo_para_o_mais_antigo`
- `TestIndicadoresGerais.test_sem_dados_no_mes`
- `TestIndicadoresGerais.test_setor_fora_do_cofre_ainda_conta_no_total`
- `TestIndicadoresGerais.test_setores_ordenados_e_pendentes`
- `TestIndicadoresGerais.test_todos_enviaram`
- `TestIndicadoresGerais.test_totais_somam_os_setores_e_comparam_com_o_mes_anterior`
- `TestPainelBaixado.test_baixar_painel_decifra_e_alimenta_o_dashboard`
- `TestPainelBaixado.test_competencias_com_painel_so_as_fechadas_e_publicadas`
- `TestPainelBaixado.test_painel_adulterado_chave_errada_e_formato_desconhecido`
- `TestPainelBaixado.test_painel_ainda_nao_publicado_ou_competencia_aberta`
- `TestPainelBaixado.test_painel_de_outro_setor_ou_mes_e_descartado`
- `TestPainelBaixado.test_sem_conexao`

### `tests/test_datas_txt.py` (penna-nucleo)

- `TestGeradorDatas.test_todos_formatos_geram_mesmo_txt`
- `TestNormalizeDate.test_formatos`
- `TestNormalizeDate.test_invalida`
- `TestValidadorDatas.test_data_invalida_bloqueia`
- `TestValidadorDatas.test_formatos_validos_nao_bloqueiam`

### `tests/test_exportacao_opcoes.py` (não migra)

- `TestExportacaoComOpcoes.test_ambas_as_opcoes`
- `TestExportacaoComOpcoes.test_apenas_fichas`
- `TestExportacaoComOpcoes.test_apenas_txt`
- `TestExportacaoComOpcoes.test_nenhuma_opcao_avisa_e_nao_abre_dialogo`

### `tests/test_fichas.py` (penna-nucleo)

- `TestBuscaDoModeloFrozen.test_acha_modelo_no_bundle_sem_nada_ao_lado`: Cenário do bug reportado: instalação só com o .exe (one-file) —
- `TestBuscaDoModeloFrozen.test_modelo_ao_lado_do_exe_vence_o_bundle`: Padrão do penna_config.json: o que o cliente deixar/editar ao lado
- `TestBuscaDoModeloFrozen.test_modelo_original_tambem_no_bundle`: O fallback de textos acentuados (MODELO_FATURAMENTO_OCI*.xlsx)
- `TestBuscaDoModeloFrozen.test_ordem_dos_candidatos_frozen`: Ordem: ao lado do .exe → bundle → diretório do módulo → CWD.
- `TestExportarFichas.test_paginas_iguais_as_das_fichas_avulsas_e_na_ordem_da_planilha`
- `TestExportarFichas.test_pasta_de_destino_e_criada`
- `TestExportarFichas.test_pdf_tem_indice_por_paciente`
- `TestExportarFichas.test_planilha_sem_linhas_avisa`
- `TestExportarFichas.test_relata_ausencia_do_reportlab`
- `TestExportarFichas.test_um_unico_pdf_com_todas_as_fichas`
- `TestFichaEmUmaPagina.test_escala_cabe_na_pagina_e_nunca_amplia`
- `TestFichaEmUmaPagina.test_extras_entram_na_mesma_pagina_do_formulario`
- `TestFichaEmUmaPagina.test_fica_em_uma_pagina_mesmo_sem_extras`
- `TestFichaEmUmaPagina.test_linhas_sem_tinta_do_formulario_nao_ocupam_espaco`: As folgas em branco do formulário saem da ficha (a altura que elas
- `TestFichaEmUmaPagina.test_modelo_nao_quebra_mais_o_formulario`
- `TestFichaEmUmaPagina.test_pdf_tem_uma_unica_pagina`
- `TestMontarFicha.test_cobre_toda_a_linha`: Nenhuma informação da linha se perde: cada coluna COM valor sai numa
- `TestMontarFicha.test_coluna_vazia_vira_extra_com_valor`: A supressão é do vazio: preenchendo a coluna, ela aparece.
- `TestMontarFicha.test_extras_listam_colunas_fora_das_secoes`
- `TestMontarFicha.test_linha_vazia_nao_explode`
- `TestMontarFicha.test_valores_do_modelo_com_formatos`
- `TestNomeDoPdfDasFichas.test_nome_reservado_do_windows_vira_planilha`
- `TestNomeDoPdfDasFichas.test_nome_seguro_sem_caracteres_invalidos`
- `TestNomeDoPdfDasFichas.test_nome_usa_a_planilha_e_a_competencia`
- `TestNomeDoPdfDasFichas.test_sem_competencia_nao_acrescenta_mes`
- `TestOpcoesDeExportacao.test_ambas`
- `TestOpcoesDeExportacao.test_apenas_fichas`
- `TestOpcoesDeExportacao.test_apenas_txt`
- `TestOpcoesDeExportacao.test_objeto_sem_variaveis_mantem_comportamento_antigo`
- `TestSoOQueOPacienteTem.test_cid_fora_do_catalogo_nao_some_da_ficha`: CID que não está na tabela do modelo vai para os extras (não some).
- `TestSoOQueOPacienteTem.test_consulta_ausente_remove_titulo_e_nota_da_secao`
- `TestSoOQueOPacienteTem.test_consulta_do_paciente_fica_e_a_outra_sai`
- `TestSoOQueOPacienteTem.test_pdf_nao_imprime_o_catalogo_de_cids`
- `TestSoOQueOPacienteTem.test_pdf_nao_imprime_procedimento_que_nao_foi_feito`
- `TestSoOQueOPacienteTem.test_procedimento_fora_das_listas_vai_para_os_extras`: Procedimento que não está nas listas fixas não se perde:
- `TestSoOQueOPacienteTem.test_procedimento_nao_realizado_sai_da_ficha`
- `TestSoOQueOPacienteTem.test_tabela_de_cids_fica_so_com_o_cid_do_paciente`

### `tests/test_golden_txt.py` (penna-nucleo)

- `TestGoldenTxt.test_arquivo_identico_byte_a_byte`
- `TestGoldenTxt.test_cada_bloco_bate_com_o_golden`
- `TestGoldenTxt.test_estrutura_e_largura_dos_blocos`
- `TestGoldenTxt.test_golden_nao_contem_dado_real`

### `tests/test_identificacao_apac.py` (penna-nucleo)

- `TestCpfECns.test_cns_valido_nao_avisa_e_invalido_avisa`
- `TestCpfECns.test_cpf_com_pontuacao_e_sem_zero_inicial`
- `TestCpfECns.test_cpf_e_cns_juntos`
- `TestCpfECns.test_cpf_invalido_avisa_sem_mostrar_o_numero`
- `TestCpfECns.test_cpf_valido_nao_avisa`
- `TestCpfECns.test_cpf_vazio_ou_zerado_nao_avisa`
- `TestCpfECns.test_sao_hipoteses_que_so_avisam_ate_a_confirmacao`
- `TestRacaSemInformacao.test_99_e_vazia_avisam_a_partir_de_04_2023`
- `TestRacaSemInformacao.test_competencia_antiga_aceita_99`
- `TestRacaSemInformacao.test_raca_informada_nao_avisa`
- `TestRacaSemInformacao.test_valor_fora_da_tabela_continua_erro`
- `TestValidadores.test_cns_errado`
- `TestValidadores.test_cns_provisorio_e_definitivo`
- `TestValidadores.test_cpf`
- `TestValidadores.test_cpf_que_o_excel_perdeu_o_zero`

### `tests/test_janela_master.py` (não migra)

- `TestJanela.test_caixa_de_arquivo_usa_a_assinatura_do_pywebview`
- `TestJanela.test_caixa_de_varios_arquivos`
- `TestJanela.test_com_webview2_depende_da_biblioteca`
- `TestJanela.test_entrada_cai_na_janela_antiga_se_a_nova_nao_inicia`
- `TestJanela.test_leitura_da_versao_nao_quebra`
- `TestJanela.test_opcao_tk_forca_a_janela_antiga`
- `TestJanela.test_sem_webview2_nao_esta_disponivel`
- `TestPagina.test_estilo_tem_tema_claro_e_escuro`
- `TestPagina.test_ids_usados_pelo_script_existem`
- `TestPagina.test_monta_uma_pagina_unica_sem_marcadores`
- `TestPagina.test_nomes_chamados_na_ponte_existem`
- `TestPagina.test_o_script_nao_usa_apis_perigosas`
- `TestPagina.test_politica_de_seguranca_proibe_carga_externa`
- `TestPagina.test_sintaxe_do_javascript`

### `tests/test_layout_estrutura.py` (penna-nucleo)

- `TestApacBody.test_campos_somam_535_mais_o_tipo`
- `TestApacBody.test_linha_vazia_mantem_a_largura_fixa`
- `TestApacBody.test_ordem_do_layout_e_a_ordem_de_declaracao`
- `TestApacBody.test_ultima_posicao_e_sempre_n_de_pessoa_sem_cpf`
- `TestRenderTxt.test_sem_linhas_so_o_crlf_final`
- `TestRenderTxt.test_ultimo_bloco_13_perde_o_padding_e_ha_header`

### `tests/test_master.py` (não migra)

- `TestBackup.test_backup_abre_com_as_senhas_dos_masters_e_traz_os_setores`
- `TestBackup.test_backup_em_local_invalido_vira_mensagem`
- `TestBackup.test_restaurar_nao_sobrescreve_cofre_existente_nem_aceita_lixo_ou_senha_errada`
- `TestCofre.test_configurar_url_e_persistir`
- `TestCofre.test_criar_e_abrir`
- `TestCofre.test_primeiro_acesso_valida_nome_senha_e_url`
- `TestCofre.test_sem_conexao_vira_mensagem_de_usuario`
- `TestCofre.test_senha_errada_sem_cofre_e_cofre_repetido`
- `TestCofre.test_testar_rele`
- `TestCofreAntigo.test_abre_e_migra`
- `TestCompetencias.test_conferir_aponta_inconsistencias_sem_bloquear`
- `TestCompetencias.test_conferir_competencia_inexistente`
- `TestCompetencias.test_conferir_mostra_totais_e_linhas_sem_dado_pessoal`
- `TestCompetencias.test_conferir_pacote_adulterado_ou_de_outra_chave`
- `TestCompetencias.test_conferir_pacote_de_outro_setor_ou_mes_e_descartado`
- `TestCompetencias.test_conteudo_ilegivel_ou_de_formato_desconhecido`
- `TestCompetencias.test_entradas_fora_do_contrato_sao_ignoradas`: Um relé comprometido não pode injetar nome de setor/mês que vire caminho de arquivo.
- `TestCompetencias.test_fechar_competencia_inexistente_ou_reaberta`
- `TestCompetencias.test_fechar_e_publicar_passa_pela_conferencia_e_o_setor_le_o_painel`
- `TestCompetencias.test_listar_do_mais_recente_para_o_mais_antigo`
- `TestCompetencias.test_publicar_de_novo_uma_competencia_ja_fechada`
- `TestCompetencias.test_reabrir_o_setor_corrige_e_o_master_fecha_de_novo`
- `TestCompetencias.test_serie_do_painel_so_tem_meses_fechados_ate_o_publicado`
- `TestCompetencias.test_so_se_reabre_o_que_esta_fechado_e_so_se_fecha_apos_conferencia`
- `TestMasterFinal.test_analista_redefine_a_senha_do_final_e_remove_o_acesso`
- `TestMasterFinal.test_antes_de_publicar_o_final_nao_ve_nada_e_o_envio_do_setor_continua_invisivel`
- `TestMasterFinal.test_cache_do_final_e_cifrado_e_reaproveitado`
- `TestMasterFinal.test_cadastro_do_final_no_rele_e_no_cofre`
- `TestMasterFinal.test_consolidado_adulterado_fica_de_fora_com_aviso`
- `TestMasterFinal.test_consolidado_de_outro_setor_ou_mes_e_descartado`
- `TestMasterFinal.test_consolidado_traz_quem_publicou_e_nao_traz_dado_pessoal`
- `TestMasterFinal.test_exportar_exige_um_final_cadastrado`
- `TestMasterFinal.test_final_nao_faz_nada_de_analista`
- `TestMasterFinal.test_final_troca_so_a_propria_senha`
- `TestMasterFinal.test_master_analista_adicional_nao_vira_final_e_vice_versa`
- `TestMasterFinal.test_o_arquivo_do_final_nao_leva_chaves_de_setor_nem_slot_de_analista`
- `TestMasterFinal.test_o_final_nao_abre_o_pacote_do_setor_nem_o_setor_abre_o_consolidado`
- `TestMasterFinal.test_publicar_entrega_ao_setor_e_ao_final`
- `TestMasterFinal.test_reabrir_retira_o_consolidado_do_final`
- `TestMasters.test_nao_remove_a_si_mesmo_nem_inexistente`
- `TestMasters.test_novo_master_tem_token_no_rele_e_senha_propria`
- `TestMasters.test_remover_master_revoga_o_token`
- `TestMasters.test_trocar_senha_de_master`
- `TestMasters.test_validacoes_do_novo_master`
- `TestSetores.test_cadastrar_setor_gera_credencial_que_abre_com_a_senha_do_setor`
- `TestSetores.test_codigo_do_setor_aceita_minusculas_e_espacos_nas_pontas`
- `TestSetores.test_falha_do_rele_nao_deixa_setor_pela_metade`
- `TestSetores.test_girar_a_chave_mantem_a_leitura_dos_pacotes_antigos`
- `TestSetores.test_nova_credencial_de_setor_desconhecido`
- `TestSetores.test_nova_credencial_revoga_o_token_antigo`
- `TestSetores.test_setor_repetido`
- `TestSetores.test_validacoes_antes_de_tocar_no_rele`

### `tests/test_motor_regras.py` (penna-nucleo)

- `TestBasesAusentes.test_contexto_vazio_desativa_todas_as_regras_com_base`
- `TestRegistroDeRegras.test_catalogo_e_severidade_cobrem_os_mesmos_codigos`
- `TestRegistroDeRegras.test_nomes_unicos`
- `TestRegistroDeRegras.test_numero_da_apac_e_a_primeira_regra`
- `TestRegistroDeRegras.test_regra_com_base_declara_o_texto_de_desativada`
- `TestRegistroDeRegras.test_todo_codigo_do_catalogo_tem_uma_regra_que_o_emite`
- `TestRegistroDeRegras.test_todo_codigo_emitido_esta_no_catalogo`

### `tests/test_numeracao_apac.py` (penna-nucleo)

- `TestArquivos.test_lista_gravada_no_mesmo_formato_que_o_programa_le`
- `TestArquivos.test_planilha_numerada_so_muda_a_coluna_dos_numeros`
- `TestDistribuicao.test_controle_grava_e_le_o_arquivo`
- `TestDistribuicao.test_faltou_numero_do_tipo`
- `TestDistribuicao.test_numero_digitado_e_mantido_e_nao_e_dado_a_outra_linha`
- `TestDistribuicao.test_numero_digitado_fora_da_lista_so_avisa`
- `TestDistribuicao.test_numeros_usados_antes_nao_voltam_e_a_mesma_linha_reaproveita`
- `TestDistribuicao.test_o_original_nao_muda`
- `TestDistribuicao.test_outra_apac_nao_herda_numero_usado`
- `TestDistribuicao.test_primeiro_o_tipo_depois_a_ordem_das_linhas`
- `TestDistribuicao.test_procedimento_sem_tipo_definido_fica_sem_numero`
- `TestDistribuicao.test_sobras_e_usados`
- `TestEntradaNaValidacao.test_validar_arquivo_distribui_antes_de_validar`
- `TestFormatoDaSecretaria.test_aih_de_outro_mes_nao_gera_aviso_porque_nunca_e_distribuida`
- `TestFormatoDaSecretaria.test_arquivo_ja_utilizado_pelo_nome_nao_e_distribuido`
- `TestFormatoDaSecretaria.test_avisa_quando_os_numeros_sao_de_outro_mes_que_a_planilha`
- `TestFormatoDaSecretaria.test_le_cabecalho_numeros_com_hifen_e_ultima_linha_incompleta`
- `TestFormatoDaSecretaria.test_quantidade_diferente_e_tipo_trocado_avisam`
- `TestFormatoDaSecretaria.test_varios_arquivos_se_juntam_sem_repetir`
- `TestLista.test_avisa_de_ano_e_estado_misturados`
- `TestLista.test_digito_verificador_errado_e_ignorado`
- `TestLista.test_le_um_numero_por_linha_e_ignora_o_resto`
- `TestLista.test_tipo_pelo_quinto_digito`
- `TestTipoDoProcedimento.test_oci_comum_e_os_que_dependem_do_faturamento`

### `tests/test_painel_master.py` (não migra)

- `TestPainelDoMaster.test_acoes_dependem_da_situacao`
- `TestPainelDoMaster.test_competencia_padrao_e_a_mais_recente_e_a_lista_vem_ordenada`
- `TestPainelDoMaster.test_conferencia_em_json_corta_linhas_demais`
- `TestPainelDoMaster.test_fechados_listam_cada_setor_em_cada_mes`
- `TestPainelDoMaster.test_final_nao_tem_acoes_e_ve_so_publicados`
- `TestPainelDoMaster.test_graficos_e_atividade`
- `TestPainelDoMaster.test_kpis_fechamento_e_setores`
- `TestPainelDoMaster.test_lista_de_masters`
- `TestPainelDoMaster.test_o_painel_e_json_puro`
- `TestPainelDoMaster.test_sem_nenhum_envio`
- `TestVisaoDoMes.test_apacs_e_variacao_sobre_o_mes_anterior`
- `TestVisaoDoMes.test_atividade_do_mais_recente_para_o_mais_antigo`
- `TestVisaoDoMes.test_reaberta_conta_como_aguardando_o_setor`
- `TestVisaoDoMes.test_setor_que_enviou_mas_nao_esta_na_lista_aparece`
- `TestVisaoDoMes.test_uma_linha_por_setor_e_quem_nao_enviou_fica_aguardando`

### `tests/test_parse_caminho_rede.py` (não migra)

- `ParseUncTests.test_local_com_barras_normais_passa_igual`
- `ParseUncTests.test_local_continua_colapsando_barras_duplas_internas`
- `ParseUncTests.test_unc_colidado_e_preservado`
- `ParseUncTests.test_unc_com_file_url_e_preservado`
- `ParseUncTests.test_unc_entre_chaves_e_preservado`

### `tests/test_ponte_master.py` (não migra)

- `TestEntrada.test_entrar_sair_e_senha_errada`
- `TestEntrada.test_erro_inesperado_vira_mensagem_sem_traceback`
- `TestEntrada.test_primeiro_acesso_e_senhas_diferentes`
- `TestEntrada.test_saudacao_leva_o_primeiro_nome_e_nao_repete`
- `TestEntrada.test_toda_resposta_e_json`
- `TestFluxoDoAnalista.test_backup_pede_o_destino`
- `TestFluxoDoAnalista.test_cadastrar_setor_pede_o_destino_e_valida`
- `TestFluxoDoAnalista.test_dados_antigos_ler_e_lancar_varios_meses`
- `TestFluxoDoAnalista.test_dados_antigos_offline_e_cancelar`
- `TestFluxoDoAnalista.test_erros_do_servico_chegam_como_texto`
- `TestFluxoDoAnalista.test_masters_adicionar_trocar_senha_e_remover`
- `TestFluxoDoAnalista.test_nova_credencial`
- `TestFluxoDoAnalista.test_offline_nao_fala_com_o_rele_e_mantem_o_que_ja_foi_lido`
- `TestFluxoDoAnalista.test_offline_sem_nada_lido_explica_e_sair_volta_a_online`
- `TestFluxoDoAnalista.test_painel_conferir_fechar_e_reabrir`
- `TestFluxoDoAnalista.test_rele_mostra_o_hash_e_salva_e_testa`
- `TestFluxoDoAnalista.test_troca_de_competencia_nao_volta_ao_rele`
- `TestMasterFinalPelaPonte.test_final_abre_o_cofre_entregue_e_so_consulta`
- `TestMasterFinalPelaPonte.test_senha_do_analista_nao_abre_o_arquivo_do_final`
- `TestPreferencias.test_tema_padrao_escuro_grava_e_valida`
- `TestSuperficie.test_so_o_combinado_fica_exposto_a_pagina`

### `tests/test_prontuarios.py` (penna-nucleo)

- `TestConteudo.test_campos_que_o_medico_preenche_nao_recebem_nada`
- `TestConteudo.test_dados_do_paciente_nas_celulas_do_modelo`
- `TestConteudo.test_zeros_perdidos_no_excel_voltam_e_campo_vazio_fica_em_branco`
- `TestDeteccao.test_aba_sem_as_colunas_do_cadastro_nao_conta`
- `TestDeteccao.test_reconhece_o_excel_de_prontuario_e_nao_confunde_com_o_de_txt`
- `TestLeitura.test_cabecalho_com_acento_e_espaco_sobrando_e_valores_numericos`
- `TestLeitura.test_linhas_vazias_nao_contam`
- `TestLeitura.test_sem_filtro_todos_ficam_visiveis`
- `TestLeitura.test_so_as_linhas_visiveis_viram_prontuario`
- `TestModelo.test_as_duas_paginas_cabem_em_a4`
- `TestModelo.test_modelo_nao_tem_nenhum_dado_de_paciente_nem_nome_de_pessoa`
- `TestPdf.test_duas_paginas_por_paciente_na_ordem_recebida`
- `TestPdf.test_nome_do_arquivo_e_seguro`
- `TestPdf.test_sem_pacientes_recusa`
- `TestTela.test_excel_de_prontuario_muda_a_tela_e_gera_o_pdf`
- `TestTela.test_lista_inteira_pergunta_antes_de_gerar`

### `tests/test_remessa.py` (penna-nucleo)

- `TestComprovante.test_comprovante_no_formato_relexp`
- `TestComprovante.test_comprovante_substituicao_mostra_campo`
- `TestDemonstrativo.test_demonstrativo_estilo_r0201`
- `TestDemonstrativo.test_demonstrativo_multiplas_apacs`
- `TestRegistro.test_historico_detecta_apac_exportada`
- `TestRegistro.test_registrar_remessa_gera_pacote_completo`
- `TestRegistro.test_resumo_conta_apacs_e_registros`
- `TestRemessaUtf8EHistorico.test_historico_le_os_dois_layouts_de_pasta`
- `TestRemessaUtf8EHistorico.test_remessa_json_e_utf8`

### `tests/test_remessa_golden.py` (penna-nucleo)

- `TestRemessaGolden.test_comprovante`
- `TestRemessaGolden.test_demonstrativo`

### `tests/test_resumo.py` (penna-nucleo)

- `TestAgregacao.test_ainda_pequena_perde_tambem_o_municipio`
- `TestAgregacao.test_celula_grande_fica_detalhada`
- `TestAgregacao.test_celula_pequena_perde_faixa_e_sexo_mas_mantem_o_municipio`
- `TestAgregacao.test_codigo_de_procedimento_curto_e_completado_e_invalido_e_ignorado`
- `TestAgregacao.test_linhas_sem_procedimento_e_valores_faltando`
- `TestAgregacao.test_minimo_configuravel`
- `TestAgregacao.test_nenhuma_celula_detalhada_abaixo_do_minimo`
- `TestAgregacao.test_saida_deterministica_e_data_injetavel`
- `TestAgregacao.test_secundarios_somam_e_codigo_repetido_conta_uma_apac`
- `TestFaixaEtaria.test_aniversario_ainda_nao_ocorrido_na_competencia`
- `TestFaixaEtaria.test_formatos_de_data_e_dados_ruins`
- `TestFaixaEtaria.test_limites_das_faixas`
- `TestSemDadosPessoais.test_campos_do_resumo_sao_so_os_do_contrato`
- `TestSemDadosPessoais.test_nenhum_valor_pessoal_chega_ao_resumo`
- `TestSemDadosPessoais.test_responsavel_e_so_texto_curto`
- `TestVersao.test_resumo_enviado_informa_a_versao_do_programa`
- `TestVersao.test_versao_do_pacote_acompanha_o_pyproject`

### `tests/test_saudacao.py` (não migra)

- `TestPeriodo.test_limites`
- `TestPrimeiroNome.test_pega_o_primeiro_nome_e_arruma_a_caixa`
- `TestPrimeiroNome.test_sem_nome`
- `TestSorteio.test_deterministico_com_a_mesma_semente`
- `TestSorteio.test_lista_bem_formada`
- `TestSorteio.test_nenhuma_frase_depende_do_genero`
- `TestSorteio.test_nunca_repete_a_anterior`
- `TestSorteio.test_saudar_devolve_so_o_texto`
- `TestSorteio.test_sem_nome_so_cumprimenta`
- `TestSorteio.test_so_frases_do_periodo_certo`
- `TestSorteio.test_toda_frase_leva_o_nome`
- `TestSorteio.test_varia_de_verdade`

### `tests/test_secretaria.py` (não migra)

- `TestCabecalho.test_campos_invalidos`
- `TestCofre.test_adulteracao_do_conteudo`
- `TestCofre.test_cada_master_abre_com_a_propria_senha`
- `TestCofre.test_cofre_gravado_antes_dos_hashes_ainda_abre`
- `TestCofre.test_fluxo_completo_master_cria_setor_setor_envia_master_le`
- `TestCofre.test_gravar_de_novo_muda_o_nonce_e_mantem_o_conteudo`
- `TestCofre.test_master_repetido_vazio_e_senha_fraca`
- `TestCofre.test_nada_sensivel_em_claro`
- `TestCofre.test_parametros_absurdos_no_arquivo_sao_recusados`
- `TestCofre.test_remover_master`
- `TestCofre.test_senha_errada_e_arquivo_invalido`
- `TestCofre.test_setores_e_rotacao_de_chaves`
- `TestCofre.test_trocar_senha_de_um_master_nao_afeta_os_outros`
- `TestCofre.test_url_e_hash_do_token_do_setor_persistem`
- `TestCredencial.test_acentos_equivalentes_valem_como_a_mesma_senha`
- `TestCredencial.test_arquivos_invalidos`
- `TestCredencial.test_credencial_incompleta`
- `TestCredencial.test_ida_e_volta`
- `TestCredencial.test_parametros_do_kdf_sao_autenticados_e_limitados`
- `TestCredencial.test_piso_da_senha_e_de_8_caracteres`
- `TestCredencial.test_segredos_nao_aparecem_no_arquivo`
- `TestCredencial.test_senha_errada_e_adulteracao_dao_a_mesma_mensagem`
- `TestCredencial.test_senha_fraca_e_recusada`
- `TestCredencial.test_trocar_senha`
- `TestPacote.test_byte_alterado`
- `TestPacote.test_cabecalho_com_campo_invalido_ou_versao_futura`
- `TestPacote.test_cabecalho_trocado_e_recusado`: Reaproveitar o pacote de um setor em outro (trocando o cabeçalho) invalida a etiqueta.
- `TestPacote.test_chave_com_tamanho_errado`
- `TestPacote.test_chave_errada`
- `TestPacote.test_conteudo_nao_aparece_em_claro`
- `TestPacote.test_formatos_invalidos`
- `TestPacote.test_ida_e_volta`
- `TestPacote.test_layout_do_contrato`
- `TestPacote.test_ler_cabecalho_serve_para_escolher_a_chave`
- `TestPacote.test_nonce_novo_a_cada_pacote`
- `TestSegredos.test_token_hash_e_chave`

### `tests/test_secretaria_envio.py` (não migra)

- `TestAcesso.test_arquivo_que_nao_e_credencial`
- `TestAcesso.test_instalar_e_desbloquear`
- `TestAcesso.test_senha_errada_e_sem_credencial`
- `TestAcesso.test_trocar_credencial_substitui_a_anterior`
- `TestClienteRele.test_codigos_transitorios`
- `TestClienteRele.test_corpo_da_requisicao_e_resposta`
- `TestClienteRele.test_painel_decodifica`
- `TestClienteRele.test_recusa_do_rele_vira_erro_com_codigo`
- `TestClienteRele.test_resposta_que_nao_e_json_e_transitoria`
- `TestClienteRele.test_sem_servidor_e_sem_conexao`
- `TestClienteRele.test_url_precisa_ser_https_ou_local`
- `TestClienteRele.test_urllib_segue_o_redirecionamento_do_apps_script`: O Apps Script responde ao POST com 302 e a resposta vem num GET: o transporte padrão precisa disso.
- `TestEnvio.test_competencia_fechada_e_recusa_definitiva`
- `TestEnvio.test_conflito_de_versao_regrava_o_pacote_com_a_proxima`
- `TestEnvio.test_credencial_revogada`
- `TestEnvio.test_envio_online_chega_cifrado_e_a_fila_fica_vazia`
- `TestEnvio.test_falha_do_rele_no_meio_deixa_o_envio_na_fila`
- `TestEnvio.test_o_que_sai_do_computador_nao_tem_dado_pessoal`
- `TestEnvio.test_pendencia_antiga_segue_junto_com_o_proximo_envio`
- `TestEnvio.test_pendencia_descartada_vira_aviso`
- `TestEnvio.test_reenvio_usa_versao_maior`
- `TestEnvio.test_resumo_pronto`
- `TestEnvio.test_resumo_recusa_competencia_ruim_e_planilha_sem_procedimento`
- `TestEnvio.test_sem_conexao_guarda_na_fila_e_sincronizar_envia`
- `TestEnvio.test_tipos`
- `TestEnvio.test_versao_continua_a_da_secretaria_mesmo_sem_historico_local`
- `TestFila.test_adicionar_listar_ler_remover`
- `TestFila.test_arquivos_corrompidos_sao_ignorados`
- `TestFila.test_falha_de_item_ja_substituido_nao_deixa_lixo`
- `TestFila.test_falhas_contam_tentativas`
- `TestFila.test_recibos_ficam_limitados`
- `TestFila.test_ultima_versao_sobrevive_ao_envio`
- `TestFila.test_versao_nova_substitui_a_antiga_da_mesma_competencia`

### `tests/test_servicos.py` (penna-nucleo)

- `TestArquivos.test_planilha_excel_exige_extensao_e_existencia`
- `TestArquivos.test_tamanho_legivel`
- `TestMensagens.test_dialogo_final_completo`
- `TestMensagens.test_rotulo_so_do_que_saiu`
- `TestMensagens.test_so_fichas_nao_menciona_txt`
- `TestMensagens.test_status_com_e_sem_avisos`
- `TestMensagens.test_status_resume_as_regras_desativadas`
- `TestPlano.test_algo_a_exportar`

### `tests/test_sigtap_automatico.py` (revisar)

- `TestResolverSigtap.test_escolha_manual_vence_o_cache`
- `TestResolverSigtap.test_sem_zip_em_cache_devolve_vazio_para_fallback_local`
- `TestResolverSigtap.test_usa_mes_da_planilha_quando_zip_em_cache`
- `TestSigtapSelectorAutomatico.test_automatico_escolhido_a_mao_fica_em_automatico`
- `TestSigtapSelectorAutomatico.test_baixa_automaticamente_quando_mes_so_no_ftp`
- `TestSigtapSelectorAutomatico.test_download_concluido_notifica_on_change`
- `TestSigtapSelectorAutomatico.test_download_falho_permite_nova_tentativa`
- `TestSigtapSelectorAutomatico.test_foca_mes_quando_ja_em_cache`
- `TestSigtapSelectorAutomatico.test_foco_pendente_aplica_quando_listas_concluem`
- `TestSigtapSelectorAutomatico.test_mes_ausente_no_ftp_volta_para_automatico_com_aviso`
- `TestSigtapSelectorAutomatico.test_mes_escolhido_fica_nas_proximas_planilhas`
- `TestSigtapSelectorAutomatico.test_mes_escolhido_sem_ftp_avisa_falta_de_conexao`
- `TestSigtapSelectorAutomatico.test_nao_sobrescreve_escolha_manual_do_usuario`
- `TestSigtapSelectorAutomatico.test_sem_ftp_o_combobox_ainda_oferece_os_ultimos_meses`: Rede que bloqueia o FTP: antes sobrava só "Automático" e o usuário não podia escolher o mês.
- `TestSigtapSelectorAutomatico.test_ultimos_meses_viram_o_ano`
- `TestSincronizacaoNaApp.test_delega_ao_seletor`
- `TestSincronizacaoNaApp.test_erro_no_seletor_e_contido`
- `TestSincronizacaoNaApp.test_sem_competencia_nao_faz_nada`
- `TestSincronizacaoNaApp.test_sem_seletor_nao_quebra`
- `TestSincronizacaoNoFluxoReal.test_run_conversion_sincroniza_seletor_com_o_mes`
- `TestSincronizacaoNoFluxoReal.test_test_load_sincroniza_seletor_com_o_mes`

### `tests/test_sigtap_zip.py` (penna-nucleo)

- `TestZipAlimentaOValidador.test_cid_de_3_caracteres_existe_na_tabela_do_zip`
- `TestZipAlimentaOValidador.test_idade_maxima_dispara_com_catalogo_do_zip`
- `TestZipAlimentaOValidador.test_idade_minima_do_zip_dispara`
- `TestZipSigtapMesmoEsquemaDoDbf.test_s_cid_restricao_sexo_como_no_dbf_e_categoria_de_3`
- `TestZipSigtapMesmoEsquemaDoDbf.test_s_pa_chaves_e_codigo_de_9_digitos`
- `TestZipSigtapMesmoEsquemaDoDbf.test_s_pa_idade_em_anos_e_sexo_como_no_dbf`
- `TestZipSigtapMesmoEsquemaDoDbf.test_tabelas_relacionais_com_9_digitos`

### `tests/test_tarefas_ui.py` (não migra)

- `TestGuardaDeReentrada.test_run_conversion_nao_reentra`
- `TestIniciarTarefa.test_concluso_entrega_resultado_na_thread_principal`
- `TestIniciarTarefa.test_erro_da_funcao_vai_para_o_callback`
- `TestIniciarTarefa.test_tarefa_nova_cancela_a_anterior`

### `tests/test_ui_dashboard.py` (não migra)

- `TestEscalas.test_teto_do_eixo_e_cores`
- `TestGraficos.test_area_rolavel_acompanha_o_conteudo`
- `TestGraficos.test_barras_horizontais_altura_acompanha_as_linhas_e_corta_rotulo_longo`
- `TestGraficos.test_barras_horizontais_sem_dados_usa_a_mensagem_pedida`
- `TestGraficos.test_barras_verticais_desenham_barras_grade_e_rotulos`
- `TestGraficos.test_barras_verticais_vazio`
- `TestGraficos.test_cartao_kpi_mostra_variacao_so_quando_existe`
- `TestGraficos.test_dica_ao_passar_o_mouse_e_some_ao_sair`
- `TestGraficos.test_rosca_com_uma_categoria_fecha_o_anel_e_sem_dados_avisa`
- `TestGraficos.test_rosca_um_arco_por_categoria_e_percentuais`
- `TestGraficos.test_rotulo_do_eixo_que_nao_cabe_e_cortado`
- `TestIntegracaoNoConversor.test_abre_o_dashboard_da_competencia_mais_recente`
- `TestIntegracaoNoConversor.test_botao_painel_existe_e_esta_livre`
- `TestIntegracaoNoConversor.test_erro_ao_abrir_vira_mensagem_e_acesso_cancelado_nao_faz_nada`
- `TestIntegracaoNoConversor.test_falha_ao_trocar_volta_o_seletor`
- `TestIntegracaoNoConversor.test_sem_painel_publicado_explica_o_porque`
- `TestIntegracaoNoConversor.test_trocar_de_competencia_baixa_o_outro_painel_e_guarda`
- `TestIntegracaoNoMaster.test_painel_geral_abre_com_o_mes_mais_recente_e_recalcula_ao_trocar`
- `TestIntegracaoNoMaster.test_painel_geral_sem_resumos_avisa`
- `TestJanela.test_competencia_nova_entra_no_seletor`
- `TestJanela.test_dashboard_do_setor_mostra_kpis_e_graficos`
- `TestJanela.test_metrica_alterna_serie_e_botoes`
- `TestJanela.test_painel_geral_mostra_setores_e_avisos`
- `TestJanela.test_trocar_competencia_chama_quem_abriu_e_mostra_o_resultado`
- `TestJanela.test_trocar_para_a_mesma_competencia_ou_sem_resposta_imediata`

### `tests/test_ui_master.py` (não migra)

- `TestBackupNaTela.test_botao_de_backup_grava_e_avisa`
- `TestBackupNaTela.test_primeiro_acesso_oferece_restaurar_backup`
- `TestDialogoFormulario.test_caixa_de_selecao`
- `TestDialogoFormulario.test_cancelar`
- `TestDialogoFormulario.test_erro_do_servico_mantem_aberto_e_mostra_o_motivo`
- `TestDialogoFormulario.test_senhas_que_nao_conferem`
- `TestDialogoFormulario.test_sucesso_fecha_com_o_resultado`
- `TestMastersPorPapel.test_adicionar_master_final_marca_o_papel`
- `TestMastersPorPapel.test_entregar_o_cofre_do_final`
- `TestMastersPorPapel.test_final_so_ve_a_propria_senha_no_dialogo_de_masters`
- `TestMastersPorPapel.test_lista_mostra_o_papel_de_cada_master_e_o_analista_ve_as_acoes_de_gestao`
- `TestOutrosDialogos.test_conferencia_limita_as_linhas_mostradas`
- `TestOutrosDialogos.test_conferencia_mostra_totais_problemas_e_linhas`
- `TestOutrosDialogos.test_hash_do_master_e_copiar`
- `TestOutrosDialogos.test_masters_lista_e_nao_remove_a_si_mesmo`
- `TestOutrosDialogos.test_rele_salva_e_testa`
- `TestTela.test_ao_entrar_o_master_e_saudado_pelo_primeiro_nome`
- `TestTela.test_atualizar_do_final_le_o_consolidado_e_nao_a_lista_dos_setores`
- `TestTela.test_botoes_dependem_da_situacao_da_competencia`
- `TestTela.test_conferir_abre_o_dialogo_com_a_situacao`
- `TestTela.test_entrar_com_cofre_mostra_o_master_e_atualiza`
- `TestTela.test_entrar_sem_cofre_e_cancelar_fecha_a_janela`
- `TestTela.test_erro_de_tarefa_vira_mensagem_de_usuario`
- `TestTela.test_fechar_e_publicar_confirma_e_atualiza`
- `TestTela.test_fechar_recusado_na_confirmacao_nao_faz_nada`
- `TestTela.test_final_nao_confere_nem_fecha`
- `TestTela.test_nova_credencial_exige_um_setor_conhecido`
- `TestTela.test_primeiro_acesso_mostra_o_hash_para_o_rele`
- `TestTela.test_reabrir_confirma_e_chama_o_servico`
- `TestTela.test_restaurar_backup_no_primeiro_acesso`
- `TestTela.test_restaurar_cancelado_fecha_a_janela`
- `TestTela.test_sem_selecao_nada_habilitado_e_lista_vazia_avisa`
- `TestTela.test_sem_url_pede_para_configurar_o_rele`
- `TestTela.test_tabela_mostra_competencia_versao_e_painel`
- `TestTela.test_tela_do_master_final_mostra_so_o_consolidado`

### `tests/test_ui_secretaria.py` (não migra)

- `TestDialogoSenha.test_outra_credencial_e_cancelar`
- `TestDialogoSenha.test_senha_certa_devolve_a_credencial`
- `TestDialogoSenha.test_senha_errada_mostra_o_erro_e_continua_aberto`
- `TestDialogoSenha.test_senha_vazia_nao_chama_o_servico`
- `TestOutrosDialogos.test_confirmacao_mostra_os_numeros_e_a_garantia`
- `TestOutrosDialogos.test_status_lista_competencias_mais_recentes_primeiro`
- `TestOutrosDialogos.test_status_sem_conexao_e_vazio`
- `TestTelaPrincipal.test_acesso_cancelado_nao_guarda_nada`
- `TestTelaPrincipal.test_acesso_pede_credencial_depois_senha_e_guarda_na_sessao`
- `TestTelaPrincipal.test_botoes_comecam_desabilitados_para_envio_e_status_livre`
- `TestTelaPrincipal.test_cancelar_na_confirmacao_nao_envia`
- `TestTelaPrincipal.test_enviar_sem_planilha_pronta_nao_pede_acesso`
- `TestTelaPrincipal.test_erro_do_envio_aparece_com_a_mensagem_do_servico`
- `TestTelaPrincipal.test_fluxo_de_envio_com_sucesso`
- `TestTelaPrincipal.test_sem_conexao_avisa_que_ficou_guardado`
- `TestTelaPrincipal.test_trocar_credencial_volta_a_escolher_arquivo`

### `tests/test_ui_widgets.py` (não migra)

- `TestBotao.test_comando_so_dispara_habilitado`
- `TestCard.test_altura_acompanha_o_conteudo`
- `TestChip.test_largura_cresce_com_o_texto`
- `TestDropZone.test_configure_aceita_text_do_codigo_antigo`
- `TestDropZone.test_estados_e_validacao`
- `TestOpcao.test_clique_alterna_a_variavel`
- `TestPainelErros.test_alternar_avisos`
- `TestPainelErros.test_erros_vem_antes_dos_avisos`
- `TestPainelErros.test_fonte_e_fechar`

### `tests/test_validador_exportacao.py` (penna-nucleo)

- `TestAvisosEIdade.test_codigo_000016_idade_maxima_com_catalogo`
- `TestAvisosEIdade.test_codigo_000016_idade_minima`
- `TestAvisosEIdade.test_codigo_030001_cnes_divergente_e_aviso`
- `TestAvisosEIdade.test_codigo_030008_habilitacao_nao_bloqueia`
- `TestAvisosEIdade.test_sem_catalogo_regra_de_idade_fica_desativada`
- `TestFormatoRconsist.test_bloqueia_apenas_err`
- `TestFormatoRconsist.test_formato_linha_idem_rconsist`
- `TestFormatoRconsist.test_rotulos_textuais_corpo_habili_cnes`
- `TestFormatoRconsist.test_seq_reinicia_por_apac`
- `TestIntegracao.test_bases_do_sistema_antigo_quando_disponiveis`: C:/APAC presente: S_CEP carregada como conjunto grande e sem o CEP 00000000.
- `TestIntegracao.test_resumo`
- `TestRegrasCorpo.test_codigo_000005_apac_vazia_ou_zerada`
- `TestRegrasCorpo.test_codigo_000024_mensagem_exata_do_rconsist`
- `TestRegrasCorpo.test_codigo_000024_secundario_zero`
- `TestRegrasCorpo.test_codigo_010022_cep_nao_encontrado`
- `TestRegrasCorpo.test_codigo_010025_nascimento_invalida`
- `TestRegrasCorpo.test_codigo_010027_raca_invalida`
- `TestRegrasCorpo.test_codigo_010032_logradouro_invalido`
- `TestRegrasCorpo.test_codigo_010042_solicitacao_antes_do_nascimento`
- `TestRegrasCorpo.test_codigo_010083_encerramento_maior_que_fim`
- `TestRegrasCorpo.test_competencia_divergente_bloqueia`
- `TestRegrasCorpo.test_linha_valida_nao_gera_ocorrencias`
- `TestRegrasCorpo.test_planilha_vazia_bloqueia`
- `TestRegrasCorpo.test_raca_99_sem_informacao_valida`

### `tests/test_validador_regras.py` (penna-nucleo)

- `TestCatalogoUsaCompetenciaDaPlanilha.test_competencia_anterior_a_tabela_desativa_a_regra`
- `TestCatalogoUsaCompetenciaDaPlanilha.test_usa_a_vigente_na_competencia_e_nunca_uma_futura`
- `TestCatalogoUsaCompetenciaDaPlanilha.test_validar_planilha_passa_a_competencia_da_planilha`
- `TestRegrasDesativadas.test_bases_ausentes_sao_listadas`
- `TestRegrasDesativadas.test_bases_injetadas_nao_sao_desativadas`
- `TestRegrasDesativadas.test_resultado_continua_sendo_lista_de_ocorrencias`
- `TestSeveridadeDasRegras.test_000005_estrutural_continua_bloqueando`
- `TestSeveridadeDasRegras.test_010084_e_aviso_no_codigo_e_no_catalogo`
- `TestSeveridadeDasRegras.test_hipotese_nao_bloqueia_ate_confirmar`
- `TestSeveridadeDasRegras.test_regras_oficiais_continuam_err`
- `TestTextoRegrasDesativadas.test_texto_para_a_ui`

### `tests/test_validador_sigtap.py` (penna-nucleo)

- `TestCatalogo.test_novos_codigos_documentados`
- `TestCid.test_010040_cid_inexistente`
- `TestCid.test_010041_cid_restrito_ao_sexo`
- `TestCid.test_cid_compativel_com_sexo`
- `TestCid.test_cid_valido_categoria_aceita`
- `TestHabilitacaoReal.test_030008_com_s_paha_e_xupsha`
- `TestHabilitacaoReal.test_sem_bases_mantem_lista_fixa_do_fallback`
- `TestHistoricoRemessa.test_010084_apac_ja_exportada`
- `TestHistoricoRemessa.test_apac_nova_passa`
- `TestParPrincipalSecundario.test_000008_qtd_acima_do_maximo_do_par`
- `TestParPrincipalSecundario.test_000008_qtd_acima_do_maximo_do_procedimento`
- `TestParPrincipalSecundario.test_000009_secundario_nao_permitido`
- `TestParPrincipalSecundario.test_qtd_dentro_do_limite_ok`
- `TestParPrincipalSecundario.test_secundario_do_par_nao_gera_000009`
- `TestRegraCondicionada.test_030009_principal_0009_impede_secundarios`
- `TestRegraCondicionada.test_secundarios_zerados_nao_disparam_0009`
- `TestSecundarioObrigatorio.test_000006_principal_sem_secundario`
- `TestSecundarioObrigatorio.test_principal_com_secundario_nao_gera_000006`
- `TestSexoProcedimento.test_000007_sexo_restrito`
- `TestSexoProcedimento.test_sexo_a_ou_vazio_libera`
- `TestSexoProcedimento.test_sexo_compativel_sem_ocorrencia`

### `tests/test_validador_texto_txt.py` (penna-nucleo)

- `TestCaracteres.test_acentos_do_portugues_passam`
- `TestCaracteres.test_caractere_fora_do_cp1252_bloqueia`
- `TestCaracteres.test_controle_quebra_o_layout_e_bloqueia`
- `TestCaracteres.test_gerador_nao_troca_por_interrogacao`
- `TestCatalogo.test_codigos_novos_documentados_com_severidade`
- `TestTamanhoMaximo.test_larguras_dos_demais_campos`
- `TestTamanhoMaximo.test_no_limite_nao_avisa`
- `TestTamanhoMaximo.test_texto_acima_da_largura_avisa_truncamento`

### `tests/test_versao_mes.py` (penna-nucleo)

- `TestCabecalhoUsaVersaoEscolhida.test_escolha_entra_no_cabecalho`
- `TestCabecalhoUsaVersaoEscolhida.test_sem_escolha_usa_o_padrao_automatico`
- `TestCabecalhoUsaVersaoEscolhida.test_valor_curto_ou_longo_nao_quebra_os_134_chars`
- `TestConfigDeFabrica.test_mapa_historico_presente`
- `TestGetVersao.test_aceita_formatos_de_data_da_competencia`
- `TestGetVersao.test_escolha_do_usuario_sobrepoe_historico_e_padrao`
- `TestGetVersao.test_historico_do_mes`
- `TestGetVersao.test_padrao_automatico_quando_nao_ha_entradas`
- `TestNormalizarVersao.test_formatos`
- `TestSetVersaoMes.test_competencia_invalida_retorna_false_sem_gravar`
- `TestSetVersaoMes.test_config_corrompido_retorna_false_sem_apagar_o_arquivo`
- `TestSetVersaoMes.test_grava_e_remove_a_escolha_preservando_o_historico`
- `TestSetVersaoMes.test_outros_campos_do_config_sao_preservados`

### `tests_ficha/test_acesso_e_dados.py` (penna-web)

- `TestAuditoria.test_diferencas_so_mostram_o_que_mudou`
- `TestAuditoria.test_nunca_altera_nem_apaga`
- `TestAuditoria.test_registra_e_lista_do_mais_novo_para_o_mais_antigo`
- `TestBanco.test_abrir_de_novo_nao_refaz_a_migracao`
- `TestBanco.test_migracao_cria_as_tabelas_e_a_versao`
- `TestBanco.test_transacao_aninhada_participa_da_externa`
- `TestBanco.test_transacao_desfaz_tudo_se_der_erro`
- `TestUsuarios.test_cria_e_entra`
- `TestUsuarios.test_digitador_precisa_de_setor`
- `TestUsuarios.test_nunca_revoga_o_ultimo_administrador`
- `TestUsuarios.test_revogar_bloqueia_o_acesso`
- `TestUsuarios.test_senha_curta_e_login_repetido`
- `TestUsuarios.test_senha_errada_e_login_inexistente_dao_a_mesma_resposta`
- `TestUsuarios.test_senha_nunca_fica_em_texto_nem_na_auditoria`
- `TestUsuarios.test_trocar_e_redefinir_senha`

### `tests_ficha/test_arquitetura_e_guarda.py` (não migra)

- `TestCamadas.test_cada_camada_so_importa_as_de_baixo`
- `TestCamadas.test_o_conversor_nao_importa_a_ficha_de_forma_estatica`: Só o acréscimo em app.py conhece a ficha, e por import dinâmico (assim ela não entra no executável de produção).
- `TestCamadas.test_servicos_nao_importam_a_tela`
- `TestGuardaDeNaoInterferencia.test_app_do_conversor_so_ganhou_linhas`
- `TestGuardaDeNaoInterferencia.test_so_acrescentou_ao_que_existia`

### `tests_ficha/test_beta_main.py` (não migra)

- `TestArraste.test_a_pagina_oferece_o_destino_do_arraste`
- `TestArraste.test_evento_vazio_ou_estranho_nao_quebra`
- `TestArraste.test_pega_so_os_arquivos_com_caminho_completo`
- `TestBetaAbreDireto.test_abre_a_ficha_sem_passar_pelo_conversor`
- `TestBetaAbreDireto.test_o_conversor_de_producao_nao_tem_gancho_da_ficha`
- `TestBetaAbreDireto.test_sem_webview2_avisa_e_nao_abre`

### `tests_ficha/test_catalogo.py` (penna-web)

- `TestCatalogo.test_acha_as_ocis`
- `TestCatalogo.test_busca_por_nome_e_por_codigo`
- `TestCatalogo.test_pacote_da_oci_de_oftalmologia`
- `TestCatalogo.test_procedimento_inexistente`

### `tests_ficha/test_cids.py` (penna-web)

- `TestCids.test_aceita_o_codigo_com_pontuacao_e_procedimento_sem_lista_vem_vazio`
- `TestCids.test_cada_procedimento_tem_a_sua_lista`
- `TestCids.test_competencia_futura_usa_a_mais_nova_que_existe`
- `TestCids.test_oci_de_oftalmologia_aceita_cids_de_olho_com_nome`

### `tests_ficha/test_estoque_numeros.py` (penna-web)

- `TestAvisos.test_aviso_de_estoque_baixo_pelo_maior_entre_20_e_15_por_cento`
- `TestAvisos.test_mes_sem_nenhum_numero_avisa`
- `TestAvisos.test_poucos_importados_usam_o_minimo_de_20`
- `TestConcorrencia.test_varias_conexoes_ao_mesmo_tempo_nunca_repetem_numero`
- `TestImportar.test_a_importacao_fica_na_auditoria`
- `TestImportar.test_arquivo_ja_utilizada_entra_como_usado`
- `TestImportar.test_arquivo_sem_mes_exige_que_o_mes_seja_escolhido`
- `TestImportar.test_mes_escolhido_diferente_do_cabecalho_e_recusado`
- `TestImportar.test_numero_que_ja_existe_nao_entra_de_novo`
- `TestImportar.test_numeros_de_varios_tipos_ficam_cada_um_no_seu`
- `TestImportar.test_previa_nao_grava_e_importar_grava_no_mes_do_cabecalho`
- `TestPelaPonte.test_baixar_grava_um_numero_por_linha`
- `TestPelaPonte.test_cancelar_a_escolha_nao_faz_nada`
- `TestPelaPonte.test_digitador_ve_mas_nao_importa_e_master_nao_ve`
- `TestPelaPonte.test_escolher_previa_e_importar`
- `TestPelaPonte.test_painel_avisa_so_o_analista`
- `TestReservar.test_baixar_sobras_e_usados`
- `TestReservar.test_devolver_antes_de_enviar_e_travar_depois`
- `TestReservar.test_entrega_na_ordem_e_so_do_mes_pedido`
- `TestReservar.test_mes_sem_numero_nao_pega_de_outro_mes`

### `tests_ficha/test_fichas_e_lote.py` (penna-web)

- `TestGerar.test_conferir_mostra_o_relatorio_sem_gerar`
- `TestGerar.test_digitador_nao_gera_de_outro_setor`
- `TestGerar.test_erro_bloqueante_nao_gera_nada_e_nao_muda_estado`
- `TestGerar.test_excel_gerado_tem_as_colunas_do_conversor_e_mantem_zeros`
- `TestGerar.test_gera_txt_excel_e_pdf_unico`
- `TestGerar.test_marca_enviada_trava_numeros_e_cria_lote`
- `TestGerar.test_segundo_lote_so_leva_as_novas_e_o_excel_acumula`
- `TestGerar.test_sem_fichas_prontas`
- `TestGerar.test_txt_identico_ao_do_conversor_lendo_o_excel_gerado`: O ponto central: o que a ficha gera é byte a byte o que o Conversor gera da planilha equivalente.
- `TestPermissoesEEstados.test_analista_ve_todos_os_setores`
- `TestPermissoesEEstados.test_busca_por_nome_numero_e_filtros`
- `TestPermissoesEEstados.test_descartar_devolve_o_numero`
- `TestPermissoesEEstados.test_digitador_nao_ve_nem_mexe_em_outro_setor`
- `TestPermissoesEEstados.test_enviada_nao_pode_ser_descartada`
- `TestPermissoesEEstados.test_os_setores_tiram_do_mesmo_estoque_na_ordem`
- `TestPermissoesEEstados.test_passos_do_analista`
- `TestPermissoesEEstados.test_procedimento_que_depende_do_faturamento_nao_recebe_numero_sozinho`
- `TestPermissoesEEstados.test_reabrir_so_o_analista`
- `TestPermissoesEEstados.test_sem_numero_do_tipo_a_ficha_fica_rascunho_com_aviso`
- `TestPermissoesEEstados.test_so_usa_numero_do_mes_da_ficha`
- `TestPermissoesEEstados.test_tudo_vai_para_a_auditoria`
- `TestSalvar.test_a_linha_guardada_tem_as_colunas_do_conversor`
- `TestSalvar.test_campos_obrigatorios_da_entrada`
- `TestSalvar.test_corrigir_o_rascunho_vira_pronta`
- `TestSalvar.test_editar_ficha_pronta_mantem_o_mesmo_numero`
- `TestSalvar.test_erro_de_regra_deixa_rascunho_e_nao_gasta_numero`
- `TestSalvar.test_ficha_valida_fica_pronta_com_numero_da_faixa`
- `TestSalvar.test_paciente_inexistente`
- `TestSalvar.test_secundario_desmarcado_nao_entra`
- `TestSalvar.test_so_rascunho_sem_pedir_para_conferir`
- `TestSalvar.test_tempo_de_digitacao_fica_registrado`
- `TestSalvar.test_validade_em_meses`
- `TestUsuariosSemPermissao.test_perfis`

### `tests_ficha/test_identificacao.py` (penna-web)

- `TestIdentificacao.test_com_raca_informada_a_ficha_fica_pronta`
- `TestIdentificacao.test_linha_leva_so_o_cpf_quando_o_paciente_tem_os_dois`
- `TestIdentificacao.test_lista_de_raca_nao_oferece_99`
- `TestIdentificacao.test_raca_99_tambem_fica_como_rascunho`
- `TestIdentificacao.test_sem_raca_a_ficha_fica_como_rascunho_com_erro`

### `tests_ficha/test_importador.py` (penna-web)

- `TestImportador.test_aceita_nomes_de_coluna_alternativos`
- `TestImportador.test_cpf_que_o_excel_comeu_o_zero_e_recuperado`
- `TestImportador.test_dados_sujos_sao_limpos_e_contados`
- `TestImportador.test_importa_pacientes_unicos`
- `TestImportador.test_importar_de_novo_so_atualiza`
- `TestImportador.test_mesma_pessoa_varias_vezes_vale_a_mais_recente`
- `TestImportador.test_relatorio_so_tem_numeros_e_a_auditoria_nao_guarda_nome_nem_cpf`
- `TestImportador.test_sem_cpf_e_cpf_invalido_sao_pulados_e_contados`
- `TestImportador.test_volume_de_20_mil_linhas_em_tempo_razoavel`

### `tests_ficha/test_importador_banco.py` (penna-web)

- `TestImportadorBanco.test_cep_de_7_digitos_e_numeros_do_excel`
- `TestImportadorBanco.test_converte_os_campos`
- `TestImportadorBanco.test_cpf_invalido_entra_sem_cpf`
- `TestImportadorBanco.test_dados_sujos`
- `TestImportadorBanco.test_importar_de_novo_nao_duplica_nem_com_cpf_nem_sem`
- `TestImportadorBanco.test_linha_de_baixo_vale_mas_nao_apaga_o_que_o_de_cima_tinha`
- `TestImportadorBanco.test_mesma_pessoa_com_e_sem_cpf_vira_uma_so`
- `TestImportadorBanco.test_municipio_repetido_em_estados_vale_o_do_rio`
- `TestImportadorBanco.test_nao_apaga_o_que_ja_estava_no_cadastro`
- `TestImportadorBanco.test_previa_nao_grava_e_bate_com_a_importacao`
- `TestImportadorBanco.test_quem_estava_so_com_cns_ganha_o_cpf_sem_duplicar`
- `TestImportadorBanco.test_reconhece_a_aba`
- `TestImportadorBanco.test_relatorio_e_auditoria_so_tem_numeros`
- `TestImportadorBanco.test_sem_a_aba_de_municipios_importa_sem_ibge`
- `TestImportadorBanco.test_sem_cpf_e_sem_cns_junta_so_se_nome_mae_e_nascimento_forem_iguais`
- `TestImportadorBanco.test_sem_cpf_entra_pelo_cns`
- `TestImportadorBanco.test_texto_no_lugar_do_cpf_nao_derruba`
- `TestImportadorBanco.test_varios_sem_cpf_nao_batem_na_regra_de_cpf_unico`
- `TestImportadorBanco.test_volume_de_9_mil_linhas`
- `TestImportadorBancoPeloSite.test_previa_e_gravacao_pela_ponte`

### `tests_ficha/test_importador_profissionais.py` (penna-web)

- `TestImportadorProfissionais.test_aba_com_outro_nome`
- `TestImportadorProfissionais.test_cns_e_cpf_invalidos_sao_removidos_e_contados`
- `TestImportadorProfissionais.test_cpf_so_vem_do_proprio_medico`
- `TestImportadorProfissionais.test_importa_e_une_as_linhas_repetidas`
- `TestImportadorProfissionais.test_medico_solicitante_diferente_e_contado_e_nao_entra`
- `TestImportadorProfissionais.test_planilha_sem_as_colunas_da_erro_claro`
- `TestImportadorProfissionais.test_previa_nao_grava`
- `TestImportadorProfissionais.test_reconhece_a_planilha`
- `TestImportadorProfissionais.test_relatorio_da_auditoria_so_tem_numeros`
- `TestImportadorProfissionais.test_repetir_nao_duplica_e_nao_apaga_nem_reativa`
- `TestImportadorProfissionais.test_sem_cbo_ou_sem_nome_nao_entra`
- `TestImportadorProfissionaisPeloSite.test_previa_gravacao_e_permissao`

### `tests_ficha/test_pacientes.py` (penna-web)

- `TestBusca.test_limite_de_resultados`
- `TestBusca.test_nada_achado_e_termo_vazio`
- `TestBusca.test_o_mais_parecido_vem_primeiro_e_mostra_de_onde_veio`
- `TestBusca.test_por_cns`
- `TestBusca.test_por_cpf_com_ou_sem_pontuacao`
- `TestBusca.test_por_nome_da_mae_tambem_acha`
- `TestBusca.test_por_nome_sem_acento_e_em_qualquer_ordem`
- `TestCadastro.test_alteracao_vai_para_a_auditoria_sem_o_cpf_inteiro`
- `TestCadastro.test_campos_desconhecidos_sao_ignorados`
- `TestCadastro.test_confirmar_atualiza_a_data`
- `TestCadastro.test_nascimento_no_futuro`
- `TestCadastro.test_salvar_cria_e_depois_atualiza_pelo_cpf`
- `TestCadastro.test_sem_cpf_nao_existe`
- `TestCadastro.test_valida_o_que_falta_e_o_que_esta_errado`
- `TestNormalizacao.test_cep`
- `TestNormalizacao.test_cns_provisorio_e_definitivo`
- `TestNormalizacao.test_cpf`
- `TestNormalizacao.test_cpf_com_zero_comido_pelo_excel`
- `TestNormalizacao.test_datas`
- `TestNormalizacao.test_nome_sem_acento_e_sem_pontuacao`

### `tests_ficha/test_painel.py` (penna-web)

- `TestMeses.test_mes_anterior_e_rotulo`
- `TestPainel.test_atividade_recente_em_linguagem_simples`
- `TestPainel.test_comparacao_com_o_mes_anterior_e_serie_de_seis_meses`
- `TestPainel.test_digitador_so_conta_o_proprio_setor`
- `TestPainel.test_digitador_so_ve_a_propria_atividade`
- `TestPainel.test_lista_para_fazer_so_para_o_administrador`
- `TestPainel.test_procedimentos_mais_realizados_com_nome`
- `TestPainel.test_sem_nada_nao_quebra`
- `TestPainel.test_totais_estados_e_tempo_medio`

### `tests_ficha/test_ponte_e_pagina.py` (penna-web)

- `TestAdministracaoPelaPonte.test_importar_excel_exportar_e_backup`
- `TestAdministracaoPelaPonte.test_usuarios_profissionais_e_configuracao`
- `TestFluxoPelaPonte.test_cancelar_a_escolha_da_pasta_nao_gera_nada`
- `TestFluxoPelaPonte.test_competencia_de_trabalho`
- `TestFluxoPelaPonte.test_digitador_nao_faz_o_que_e_do_administrador`
- `TestFluxoPelaPonte.test_fluxo_completo`
- `TestFluxoPelaPonte.test_gerar_com_erro_devolve_as_ocorrencias`
- `TestFluxoPelaPonte.test_paciente_novo_com_erro_devolve_a_lista_de_problemas`
- `TestFluxoPelaPonte.test_painel_conta_as_fichas_do_mes`
- `TestFluxoPelaPonte.test_procedimentos_mais_usados_vem_primeiro_na_lista`
- `TestFluxoPelaPonte.test_setores_do_digitador_e_do_analista`
- `TestPagina.test_icones_usados_existem`
- `TestPagina.test_ids_usados_pelo_script_existem`
- `TestPagina.test_mensagem_de_grafico_vazio_fica_presa_ao_seu_quadro`: ``.sem-dados`` é absoluta: se o quadro não for posicionado, ela cobre a tela toda e engole os cliques.
- `TestPagina.test_monta_uma_pagina_unica_sem_marcadores`
- `TestPagina.test_nomes_chamados_na_ponte_existem`
- `TestPagina.test_o_fetch_so_vai_para_o_proprio_servidor`
- `TestPagina.test_o_script_nao_usa_apis_perigosas`
- `TestPagina.test_politica_de_seguranca_proibe_carga_externa`
- `TestPagina.test_sintaxe_do_javascript`
- `TestPagina.test_todos_os_metodos_publicos_da_ponte_sao_usados_pela_tela`
- `TestSessao.test_entrar_sair_e_exigir_login`
- `TestSessao.test_erro_inesperado_vira_mensagem_sem_traceback`
- `TestSessao.test_excesso_de_senhas_erradas_bloqueia_por_um_tempo`
- `TestSessao.test_primeiro_acesso_cria_o_administrador_uma_vez`
- `TestSessao.test_senhas_diferentes_no_primeiro_acesso`

### `tests_ficha/test_programa_pagamento.py` (penna-web)

- `TestOpcoes.test_cada_grupo_tem_as_suas_duas_series`
- `TestOpcoes.test_serie_9_exige_fonte_e_cpf`
- `TestPacotePelaPonte.test_pacote_traz_as_opcoes_so_quando_ha_escolha`
- `TestSalvarComPrograma.test_a_conferencia_ao_vivo_avisa_o_que_falta`
- `TestSalvarComPrograma.test_a_fonte_vai_para_o_txt_so_na_serie_9`
- `TestSalvarComPrograma.test_cirurgia_ambulatorial_serie_6`
- `TestSalvarComPrograma.test_mudar_o_mes_da_ficha_troca_o_numero`
- `TestSalvarComPrograma.test_mudar_o_programa_troca_o_numero_e_devolve_o_antigo`
- `TestSalvarComPrograma.test_sem_escolher_o_programa_a_ficha_fica_rascunho`
- `TestSalvarComPrograma.test_serie_7_usa_o_estoque_de_oci_e_serie_9_o_de_creditos`
- `TestSalvarComPrograma.test_serie_9_sem_fonte_fica_rascunho`
- `TestSalvarComPrograma.test_serie_que_nao_vale_para_o_procedimento_e_recusada`

### `tests_ficha/test_resumo_master.py` (penna-web)

- `TestMigracaoDoPerfil.test_banco_antigo_ganha_o_perfil_sem_perder_usuarios`
- `TestMigracaoDoPerfil.test_login_continua_unico`
- `TestPonteDoMaster.test_analista_ve_a_previa_e_os_envios`
- `TestPonteDoMaster.test_as_chamadas_liberadas_existem`
- `TestPonteDoMaster.test_depois_do_envio_ele_ve_so_os_totais`
- `TestPonteDoMaster.test_master_entra_e_a_tela_sabe_quem_ele_e`
- `TestPonteDoMaster.test_master_nao_envia_e_nao_chama_mais_nada`
- `TestPonteDoMaster.test_sem_envio_nao_ha_nada_para_ver`
- `TestResumo.test_descartada_nao_conta`
- `TestResumo.test_envio_fica_na_auditoria_so_com_totais`
- `TestResumo.test_master_ve_a_foto_do_envio_e_nao_o_que_mudou_depois`
- `TestResumo.test_nada_de_paciente_no_resumo`
- `TestResumo.test_so_analista_ou_administrador_envia`
- `TestResumo.test_totais_por_setor_e_procedimentos`

### `tests_ficha/test_web.py` (penna-web)

- `TestArquivos.test_a_pagina_nao_consegue_ler_arquivo_do_servidor`
- `TestArquivos.test_arquivo_enviado_por_uma_sessao_nao_vale_em_outra`
- `TestArquivos.test_arquivos_somem_quando_a_sessao_termina`
- `TestArquivos.test_backup_do_servidor_e_o_pg_dump`
- `TestArquivos.test_download_so_na_sessao_que_gerou`
- `TestArquivos.test_envio_exige_login`
- `TestArquivos.test_envio_grande_demais_e_recusado`
- `TestArquivos.test_importar_excel_enviado`
- `TestArquivos.test_numeracoes_pelo_envio_do_navegador`
- `TestGerarPeloNavegador.test_ficha_do_comeco_ao_fim_e_arquivos_para_baixar`
- `TestPrimeiroAcessoPermitido.test_com_a_variavel_ligada_a_tela_cria_o_administrador`
- `TestSessaoEAcesso.test_chamada_sem_o_cabecalho_da_pagina_e_recusada`
- `TestSessaoEAcesso.test_cookie_de_sessao_e_so_http_mesmo_site_e_seguro_por_padrao`
- `TestSessaoEAcesso.test_login_errado_e_certo_e_sessao_de_cada_pessoa`
- `TestSessaoEAcesso.test_pedido_com_argumentos_errados_nao_derruba`
- `TestSessaoEAcesso.test_primeiro_administrador_nao_se_cria_pela_internet`
- `TestSessaoEAcesso.test_sair_derruba_a_sessao`
- `TestSessaoEAcesso.test_saude_e_pagina`
- `TestSessaoEAcesso.test_sessao_sem_uso_expira`
- `TestSessaoEAcesso.test_so_metodos_publicos_da_ponte`
- `TestSessaoEAcesso.test_trava_de_senha_errada_vale_para_todas_as_sessoes`

### `tests_ficha/test_web_conversor.py` (penna-web)

- `TestConversorNumeracao.test_baixar_excel_numerado_sobras_e_usados`
- `TestConversorNumeracao.test_distribui_os_numeros_gera_e_marca_como_usados`
- `TestConversorNumeracao.test_faltam_numeros_aparece_no_relatorio`
- `TestConversorNumeracao.test_remover_a_lista`
- `TestConversorPeloNavegador.test_arquivo_que_nao_e_excel_e_codigo_inventado_sao_recusados`
- `TestConversorPeloNavegador.test_config_ausente_bloqueia_a_geracao_como_no_conversor`
- `TestConversorPeloNavegador.test_gerar_sem_planilha`
- `TestConversorPeloNavegador.test_nada_marcado_e_recusado`
- `TestConversorPeloNavegador.test_o_txt_e_identico_ao_do_conversor_instalado`
- `TestConversorPeloNavegador.test_planilha_boa_confere_e_gera_txt_comprovante_e_fichas_para_baixar`
- `TestConversorPeloNavegador.test_planilha_com_erro_nao_gera_nada_e_mostra_o_relatorio`
- `TestConversorPeloNavegador.test_sem_entrar_nao_ha_conversor`
- `TestConversorPeloNavegador.test_so_analista_e_administrador_usam`
- `TestConversorPeloNavegador.test_um_analista_nao_enxerga_a_planilha_do_outro`
- `TestConversorProntuario.test_excel_de_prontuario_gera_o_pdf`
- `TestConversorProntuario.test_prontuario_nao_gera_txt_nem_aceita_numeracao`
- `TestConversorSigtap.test_competencia_manual_invalida_e_download_que_falha`
- `TestConversorSigtap.test_estado_diz_que_base_do_mes_falta_quando_nao_esta_em_cache`
