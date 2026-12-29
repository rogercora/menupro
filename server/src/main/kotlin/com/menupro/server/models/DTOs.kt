package com.menupro.server.models

import kotlinx.serialization.Serializable

@Serializable
data class CategoriaDTO(
    val id: String,
    val nome: String,
    val descricao: String? = null,
    val ordemExibicao: Int = 0,
    val imagemUrl: String? = null,
    val ativa: Boolean = true
)

@Serializable
data class OpcaoVariacaoDTO(
    val id: String,
    val variacaoId: String,
    val nomeOpcao: String,
    val descricao: String? = null,
    val precoAdicional: Double = 0.0,
    val ordemExibicao: Int = 0,
    val disponivel: Boolean = true
)

@Serializable
data class VariacaoDTO(
    val id: String,
    val produtoId: String,
    val nomeVariacao: String,
    val tipo: String = "radio",
    val obrigatorio: Boolean = false,
    val ordemExibicao: Int = 0,
    val ativa: Boolean = true,
    val opcoes: List<OpcaoVariacaoDTO> = emptyList()
)

@Serializable
data class ProdutoDTO(
    val id: String,
    val categoriaId: String? = null,
    val categoriaNome: String? = null,
    val nome: String,
    val descricao: String? = null,
    val preco: Double,
    val precoPromocional: Double? = null,
    val imagemUrl: String? = null,
    val tempoPreparoEstimado: Int? = null,
    val disponivel: Boolean = true,
    val destaque: Boolean = false,
    val codigoBarras: String? = null,
    val atalhoCaixa: Boolean = false,
    val corBotaoCaixa: String? = null,
    val ordemCaixa: Int = 0,
    val enviarCozinha: Boolean = true,
    val ingredientes: String? = null,
    val ingredientesRemoviveis: List<String> = emptyList(),
    val alergenos: List<String> = emptyList(),
    val tagsDieta: List<String> = emptyList(),
    val calorias: Int? = null,
    val variacoes: List<VariacaoDTO> = emptyList()
)

@Serializable
data class MesaDTO(
    val id: String,
    val numero: Int,
    val status: String = "livre",
    val capacidade: Int = 4,
    val localizacao: String? = null
)

@Serializable
data class ItemPedidoDTO(
    val produtoId: String = "",
    val nomeProduto: String,
    val quantidade: Int,
    val precoUnitario: Double,
    val precoTotal: Double,
    val observacao: String? = null,
    val variacoes: List<VariacaoSelecionadaDTO> = emptyList(),
    val itemAvulso: Boolean = false,
    val enviarCozinha: Boolean? = null
)

@Serializable
data class QuickTillPaymentDTO(
    val forma: String,
    val valor: Double,
    val observacao: String? = null
)

@Serializable
data class VariacaoSelecionadaDTO(
    val opcaoId: String? = null,
    val nomeVariacao: String,
    val nomeOpcao: String,
    val precoAdicional: Double = 0.0
)

@Serializable
data class CriarPedidoRequest(
    val mesaId: String? = null,
    val mesaNumero: Int? = null,
    val clienteNome: String,
    val clienteTelefone: String? = null,
    val itens: List<ItemPedidoDTO>,
    val subtotal: Double,
    val taxaServico: Double = 0.0,
    val desconto: Double = 0.0,
    val total: Double,
    val observacoes: String? = null,
    val tipoPedido: String = "mesa",
    val fluxoTotem: Boolean = false,
    val pagamentoTotem: String? = null,
    val formaPagamentoTotem: String? = null,
    val fidelidadeCodigo: String? = null,
    val fluxoCaixaRapido: Boolean = false,
    val pagamentosBalcao: List<QuickTillPaymentDTO> = emptyList()
)

@Serializable
data class PedidoDTO(
    val id: String,
    val numeroPedido: Int,
    val mesaNumero: Int? = null,
    val clienteNome: String?,
    val status: String,
    val itens: List<ItemPedidoDTO>,
    val subtotal: Double,
    val taxaServico: Double,
    val desconto: Double,
    val total: Double,
    val horaPedido: String,
    val observacoes: String? = null,
    val statusPagamento: String = "pendente",
    val motivoCancelamento: String? = null,
    val canceladoPorNome: String? = null,
    val canceladoPorPerfil: String? = null,
    val canceladoEm: String? = null
)

@Serializable
data class ApiResponse<T>(
    val success: Boolean,
    val data: T? = null,
    val message: String? = null,
    val error: String? = null
)
