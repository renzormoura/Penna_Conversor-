/**
 * Núcleo do Penna em Java puro: as regras que hoje estão em {@code src/penna} (Python).
 *
 * <p>Pacotes (cada um só pode usar os listados em {@code ArquiteturaTest}, a mesma regra de
 * {@code tests/test_arquitetura.py}):
 *
 * <ul>
 *   <li>{@code caminhos} (penna.paths), {@code core}, {@code config}, {@code referencia} (penna.reference)
 *   <li>{@code layout} (o TXT), {@code validacao}, {@code remessa}, {@code numeracao}
 *   <li>{@code fichas} (penna.cards), {@code prontuarios}, {@code resumo}, {@code servicos} (penna.services)
 * </ul>
 *
 * <p>Sem Spring, sem banco, sem rede de propósito: o núcleo é testado sozinho, e não depende da versão do
 * Spring. O relé da Secretaria ({@code penna.secretaria}) não é migrado (decisão Q-04).
 */
package br.com.penna.nucleo;
