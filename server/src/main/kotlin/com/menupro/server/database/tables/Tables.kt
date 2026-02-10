package com.menupro.server.database.tables

import org.jetbrains.exposed.dao.id.UUIDTable
import org.jetbrains.exposed.sql.javatime.timestamp
import java.time.Instant

// Categorias table
object Categorias : UUIDTable("categorias") {
    val lojaId = uuid("loja_id")
    val nome = varchar("nome", 100)
    val descricao = text("descricao").nullable()
    val ordemExibicao = integer("ordem_exibicao").default(0)
    val imagemUrl = text("imagem_url").nullable()
    val ativa = bool("ativa").default(true)
    val createdAt = timestamp("created_at").default(Instant.now())
}

// Produtos table
object Produtos : UUIDTable("produtos") {
    val lojaId = uuid("loja_id")
    val categoriaId = uuid("categoria_id").nullable()
    val nome = varchar("nome", 255)
    val descricao = text("descricao").nullable()
    val precoBase = decimal("preco_base", 10, 2)
    val precoPromocional = decimal("preco_promocional", 10, 2).nullable()
    val imagemUrl = text("imagem_url").nullable()
    val tempoPreparoEstimado = integer("tempo_preparo_estimado").nullable()
    val disponivel = bool("disponivel").default(true)
    val ativo = bool("ativo").default(true)
    val destaque = bool("destaque").default(false)
    val createdAt = timestamp("created_at").default(Instant.now())
}

// Mesas table
object Mesas : UUIDTable("mesas") {
    val lojaId = uuid("loja_id")
    val numero = integer("numero")
    val status = varchar("status", 20).default("livre")
    val capacidade = integer("capacidade").default(4)
    val localizacao = varchar("localizacao", 50).nullable()
    val qrCodeIdentificador = varchar("qr_code_identificador", 50).nullable()
    val ativa = bool("ativa").default(true)
}

// Pedidos table
object Pedidos : UUIDTable("pedidos") {
    val lojaId = uuid("loja_id")
    val numeroPedido = integer("numero_pedido").autoIncrement()
    val tipo = varchar("tipo", 20) // mesa, delivery, para_levar
    val origem = varchar("origem", 20) // tablet_mesa, tablet_garcom, etc.
    val mesaId = uuid("mesa_id").nullable()
    val clienteNome = varchar("cliente_nome", 255).nullable()
    val clienteTelefone = varchar("cliente_telefone", 20).nullable()
    val status = varchar("status", 20).default("pendente")
    val prioridade = integer("prioridade").default(0)
    val horaPedido = timestamp("hora_pedido").default(Instant.now())
    val horaInicioPreparo = timestamp("hora_inicio_preparo").nullable()
    val horaPronto = timestamp("hora_pronto").nullable()
    val subtotalItens = decimal("subtotal_itens", 10, 2)
    val descontoValor = decimal("desconto_valor", 10, 2).default(java.math.BigDecimal.ZERO)
    val taxaServicoValor = decimal("taxa_servico_valor", 10, 2).default(java.math.BigDecimal.ZERO)
    val valorTotal = decimal("valor_total", 10, 2)
    val observacoesGerais = text("observacoes_gerais").nullable()
    val statusPagamento = varchar("status_pagamento", 20).default("pendente")
    val formaPagamento = varchar("forma_pagamento", 30).nullable()
    val pagoEm = timestamp("pago_em").nullable()
    val createdAt = timestamp("created_at").default(Instant.now())
}

// Itens do Pedido table
object ItensPedido : UUIDTable("itens_pedido") {
    val pedidoId = uuid("pedido_id").references(Pedidos.id)
    val produtoId = uuid("produto_id").nullable()
    val nomeProduto = varchar("nome_produto", 255)
    val quantidade = integer("quantidade").default(1)
    val variacoesJson = text("variacoes_json").default("[]")
    val precoUnitarioBase = decimal("preco_unitario_base", 10, 2)
    val precoAdicionalVariacoes = decimal("preco_adicional_variacoes", 10, 2).default(java.math.BigDecimal.ZERO)
    val precoUnitarioFinal = decimal("preco_unitario_final", 10, 2)
    val precoTotal = decimal("preco_total", 10, 2)
    val observacaoItem = text("observacao_item").nullable()
    val statusItem = varchar("status_item", 20).default("pendente")
    val createdAt = timestamp("created_at").default(Instant.now())
}

// Fila Cozinha table
object FilaCozinha : UUIDTable("fila_cozinha") {
    val lojaId = uuid("loja_id")
    val pedidoId = uuid("pedido_id").references(Pedidos.id)
    val itemId = uuid("item_id").references(ItensPedido.id)
    val tipoFila = varchar("tipo_fila", 20) // mesa, delivery, para_levar
    val status = varchar("status", 20).default("pendente")
    val impresso = bool("impresso").default(false)
    val horaInicioPreparo = timestamp("hora_inicio_preparo").nullable()
    val horaPronto = timestamp("hora_pronto").nullable()
    val prioridade = integer("prioridade").default(0)
    val notificadoGarcom = bool("notificado_garcom").default(false)
    val createdAt = timestamp("created_at").default(Instant.now())
}
