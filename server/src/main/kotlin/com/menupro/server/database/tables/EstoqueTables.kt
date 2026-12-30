package com.menupro.server.database.tables

import org.jetbrains.exposed.dao.id.UUIDTable
import org.jetbrains.exposed.sql.javatime.CurrentTimestamp
import org.jetbrains.exposed.sql.javatime.date
import org.jetbrains.exposed.sql.javatime.timestamp
import java.math.BigDecimal

// Stock Zones (areas like Dry Store, Chiller, Kitchen, Packaging, Front Display)
object EstoqueZonas : UUIDTable("estoque_zonas") {
    val lojaId = uuid("loja_id")
    val nome = varchar("nome", 120)
    val descricao = text("descricao").nullable()
    val ordem = integer("ordem").default(0)
    val ativo = bool("ativo").default(true)
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
    val updatedAt = timestamp("updated_at").defaultExpression(CurrentTimestamp)
}

// Stock Suppliers
object EstoqueFornecedores : UUIDTable("estoque_fornecedores") {
    val lojaId = uuid("loja_id")
    val nome = varchar("nome", 180)
    val email = varchar("email", 255).nullable()
    val telefone = varchar("telefone", 40).nullable()
    val prazoDias = integer("prazo_dias").default(1)
    val observacoes = text("observacoes").nullable()
    val ativo = bool("ativo").default(true)
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
    val updatedAt = timestamp("updated_at").defaultExpression(CurrentTimestamp)
}

// Stock Catalogue Products (ingredients, boxes, packaging — separate from sales menu)
object EstoqueProdutos : UUIDTable("estoque_produtos") {
    val lojaId = uuid("loja_id")
    val zonaId = uuid("zona_id").references(EstoqueZonas.id)
    val fornecedorId = uuid("fornecedor_id").nullable()
    val codigoTag = varchar("codigo_tag", 12)
    val etiquetaManuscrita = bool("etiqueta_manuscrita").default(false)
    val nome = varchar("nome", 255)
    val marca = varchar("marca", 120).nullable()
    val categoria = varchar("categoria", 60).default("other")
    val dicasVisuais = text("dicas_visuais").nullable()
    val unidadeContagem = varchar("unidade_contagem", 40).default("unit")
    val unidadePedido = varchar("unidade_pedido", 40).default("case")
    val fatorConversao = decimal("fator_conversao", 12, 3).default(BigDecimal.ONE)
    val profundidadePrateleira = integer("profundidade_prateleira").default(1)
    val permiteFracaoAberta = bool("permite_fracao_aberta").default(true)
    val estoqueMinimo = decimal("estoque_minimo", 12, 3).default(BigDecimal.ZERO)
    val estoqueAlvo = decimal("estoque_alvo", 12, 3).default(BigDecimal.ZERO)
    val margemSeguranca = decimal("margem_seguranca", 12, 3).default(BigDecimal.ZERO)
    val arredondarPedido = bool("arredondar_pedido").default(true)
    val custoUnitario = decimal("custo_unitario", 10, 2).default(BigDecimal.ZERO)
    val estoqueAtual = decimal("estoque_atual", 12, 3).default(BigDecimal.ZERO)
    val ativo = bool("ativo").default(true)
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
    val updatedAt = timestamp("updated_at").defaultExpression(CurrentTimestamp)
}

// Stocktake Sessions (manual or AI Vision)
object EstoqueSessoes : UUIDTable("estoque_sessoes") {
    val lojaId = uuid("loja_id")
    val zonaId = uuid("zona_id").references(EstoqueZonas.id)
    val contadoPor = uuid("contado_por")
    val contadoPorNome = varchar("contado_por_nome", 255).nullable()
    val status = varchar("status", 20).default("draft") // draft | completed
    val aiMetaJson = text("ai_meta_json").default("{}")
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
    val completedAt = timestamp("completed_at").nullable()
}

// Stocktake Session Line Items
object EstoqueItensSessao : UUIDTable("estoque_itens_sessao") {
    val sessaoId = uuid("sessao_id").references(EstoqueSessoes.id)
    val produtoId = uuid("produto_id").references(EstoqueProdutos.id)
    val aiFechadas = decimal("ai_fechadas", 12, 3).nullable()
    val aiFracaoAberta = decimal("ai_fracao_aberta", 5, 3).nullable()
    val aiOcultasEstimadas = decimal("ai_ocultas_estimadas", 12, 3).nullable()
    val aiConfianca = decimal("ai_confianca", 4, 3).nullable()
    val aiAlertaOclusao = bool("ai_alerta_oclusao").default(false)
    val aiCaixaAberta = bool("ai_caixa_aberta").default(false)
    val aiEvidencia = text("ai_evidencia").nullable()
    val aiMotivosRevisao = text("ai_motivos_revisao").default("[]")
    val finalFechadas = decimal("final_fechadas", 12, 3).default(BigDecimal.ZERO)
    val finalFracaoAberta = decimal("final_fracao_aberta", 5, 3).default(BigDecimal.ZERO)
    val ocultasFundo = decimal("ocultas_fundo", 12, 3).default(BigDecimal.ZERO)
    val totalContado = decimal("total_contado", 12, 3).default(BigDecimal.ZERO)
    val revisado = bool("revisado").default(false)
    val qtdPedidoSugerida = decimal("qtd_pedido_sugerida", 12, 3).default(BigDecimal.ZERO)
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
}

// Purchase Orders
object EstoquePedidosCompra : UUIDTable("estoque_pedidos_compra") {
    val lojaId = uuid("loja_id")
    val fornecedorId = uuid("fornecedor_id").references(EstoqueFornecedores.id)
    val status = varchar("status", 30).default("draft") // draft | approved | sent | partially_received | received
    val criadoPor = uuid("criado_por")
    val criadoPorNome = varchar("criado_por_nome", 255).nullable()
    val aprovadoPor = uuid("aprovado_por").nullable()
    val aprovadoEm = timestamp("aprovado_em").nullable()
    val enviadoEm = timestamp("enviado_em").nullable()
    val recebidoEm = timestamp("recebido_em").nullable()
    val sessoesOrigemJson = text("sessoes_origem_json").default("[]")
    val totalEstimado = decimal("total_estimado", 12, 2).default(BigDecimal.ZERO)
    val observacoes = text("observacoes").nullable()
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
}

// Purchase Order Line Items
object EstoquePedidosCompraItens : UUIDTable("estoque_pedidos_compra_itens") {
    val pedidoCompraId = uuid("pedido_compra_id").references(EstoquePedidosCompra.id)
    val produtoId = uuid("produto_id").references(EstoqueProdutos.id)
    val qtdPedida = decimal("qtd_pedida", 12, 3)
    val qtdRecebida = decimal("qtd_recebida", 12, 3).default(BigDecimal.ZERO)
    val unidadePedido = varchar("unidade_pedido", 40)
    val custoUnitario = decimal("custo_unitario", 10, 2).default(BigDecimal.ZERO)
    val totalLinha = decimal("total_linha", 12, 2).default(BigDecimal.ZERO)
}

// Goods Receiving (Supplier Deliveries)
object EstoqueRecebimentos : UUIDTable("estoque_recebimentos") {
    val lojaId = uuid("loja_id")
    val fornecedorId = uuid("fornecedor_id").references(EstoqueFornecedores.id)
    val pedidoCompraId = uuid("pedido_compra_id").nullable()
    val recebidoPor = uuid("recebido_por")
    val recebidoPorNome = varchar("recebido_por_nome", 255).nullable()
    val notaEntrega = varchar("nota_entrega", 120).nullable()
    val temperaturaC = decimal("temperatura_c", 5, 2).nullable()
    val observacoes = text("observacoes").nullable()
    val recebidoEm = timestamp("recebido_em").defaultExpression(CurrentTimestamp)
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
}

// Goods Receiving Line Items & Expiry Tracking
object EstoqueRecebimentosItens : UUIDTable("estoque_recebimentos_itens") {
    val recebimentoId = uuid("recebimento_id").references(EstoqueRecebimentos.id)
    val lojaId = uuid("loja_id")
    val produtoId = uuid("produto_id").references(EstoqueProdutos.id)
    val qtdRecebidaPedido = decimal("qtd_recebida_pedido", 12, 3).default(BigDecimal.ZERO)
    val qtdRecebidaContagem = decimal("qtd_recebida_contagem", 12, 3).default(BigDecimal.ZERO)
    val unidadeUsada = varchar("unidade_usada", 40).default("order") // order | count
    val dataValidade = date("data_validade").nullable()
    val lote = varchar("lote", 80).nullable()
    val condicao = varchar("condicao", 20).default("ok") // ok | damaged | rejected | short
    val statusLote = varchar("status_lote", 20).default("active") // active | consumed | discarded
    val observacoes = text("observacoes").nullable()
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
}

