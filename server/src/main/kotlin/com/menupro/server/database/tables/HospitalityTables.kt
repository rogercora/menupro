package com.menupro.server.database.tables

import org.jetbrains.exposed.dao.id.UUIDTable
import org.jetbrains.exposed.sql.javatime.CurrentTimestamp
import org.jetbrains.exposed.sql.javatime.date
import org.jetbrains.exposed.sql.javatime.timestamp
import java.math.BigDecimal

// Store-level Hospitality portal & lead-time configuration
object HospitalityConfiguracoes : UUIDTable("hospitality_configuracoes") {
    val lojaId = uuid("loja_id")
    val slug = varchar("slug", 100)
    val antecedenciaMinimaHoras = integer("antecedencia_minima_horas").default(24)
    val tituloPortal = varchar("titulo_portal", 180).nullable()
    val descricaoPortal = text("descricao_portal").nullable()
    val itensDevolucaoPadraoJson = text("itens_devolucao_padrao_json").default("[]")
    val ativo = bool("ativo").default(true)
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
    val updatedAt = timestamp("updated_at").defaultExpression(CurrentTimestamp)
}

// Recurring B2B departments, universities, and corporate clients
object HospitalityClientes : UUIDTable("hospitality_clientes") {
    val lojaId = uuid("loja_id")
    val organizacaoNome = varchar("organizacao_nome", 255)
    val contatoNome = varchar("contato_nome", 255)
    val contatoEmail = varchar("contato_email", 255)
    val contatoTelefone = varchar("contato_telefone", 40).nullable()
    val costCentrePadrao = varchar("cost_centre_padrao", 120).nullable()
    val notas = text("notas").nullable()
    val ativo = bool("ativo").default(true)
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
    val updatedAt = timestamp("updated_at").defaultExpression(CurrentTimestamp)
}

// Packages (priced per person) & Add-on Extras (priced per unit)
object HospitalityPacotes : UUIDTable("hospitality_pacotes") {
    val lojaId = uuid("loja_id")
    val tipo = varchar("tipo", 20).default("package") // package | extra
    val nome = varchar("nome", 180)
    val descricao = text("descricao").nullable()
    val categoria = varchar("categoria", 100).default("Catering")
    val preco = decimal("preco", 10, 2).default(BigDecimal.ZERO)
    val minimoPessoas = integer("minimo_pessoas").default(5)
    val duracaoPadraoMin = integer("duracao_padrao_min").default(120)
    val itensInclusosJson = text("itens_inclusos_json").default("[]")
    val equipamentosRetornoJson = text("equipamentos_retorno_json").default("[]")
    val alergenosJson = text("alergenos_json").default("[]")
    val tagsDietaJson = text("tags_dieta_json").default("[]")
    val envolveCozinha = bool("envolve_cozinha").default(false)
    val ativo = bool("ativo").default(true)
    val ordem = integer("ordem").default(0)
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
    val updatedAt = timestamp("updated_at").defaultExpression(CurrentTimestamp)
}

// Hospitality bookings, quotes, KDS execution status & B2B invoicing
object HospitalityEventos : UUIDTable("hospitality_eventos") {
    val lojaId = uuid("loja_id")
    val codigo = varchar("codigo", 24)
    val tokenAcompanhamento = varchar("token_acompanhamento", 64)
    val clienteB2bId = uuid("cliente_b2b_id").nullable()
    val organizacaoNome = varchar("organizacao_nome", 255)
    val contatoNome = varchar("contato_nome", 255)
    val contatoEmail = varchar("contato_email", 255)
    val contatoTelefone = varchar("contato_telefone", 40).nullable()
    val costCentrePo = varchar("cost_centre_po", 120).nullable()
    val tituloEvento = varchar("titulo_evento", 255)
    val dataEvento = date("data_evento")
    val horaInicio = varchar("hora_inicio", 5)
    val horaFim = varchar("hora_fim", 5).nullable()
    val horaRecolhimento = varchar("hora_recolhimento", 5).nullable()
    val localSala = varchar("local_sala", 255)
    val quantidadePessoas = integer("quantidade_pessoas").default(10)
    val pacoteId = uuid("pacote_id").nullable()
    val pacoteNome = varchar("pacote_nome", 255).nullable()
    val sobMedida = bool("sob_medida").default(false)
    val status = varchar("status", 32).default("quote_requested")
    val subtotal = decimal("subtotal", 12, 2).default(BigDecimal.ZERO)
    val ajusteValor = decimal("ajuste_valor", 12, 2).default(BigDecimal.ZERO)
    val taxaEntregaMontagem = decimal("taxa_entrega_montagem", 10, 2).default(BigDecimal.ZERO)
    val totalFinal = decimal("total_final", 12, 2).default(BigDecimal.ZERO)
    val pagamentoStatus = varchar("pagamento_status", 24).default("unbilled")
    val pagamentoMetodo = varchar("pagamento_metodo", 32).default("b2b_invoice")
    val faturaReferencia = varchar("fatura_referencia", 100).nullable()
    val envolveCozinha = bool("envolve_cozinha").default(false)
    val alergenosEventoJson = text("alergenos_evento_json").default("[]")
    val restricoesDieteticasJson = text("restricoes_dieteticas_json").default("[]")
    val observacoesCliente = text("observacoes_cliente").nullable()
    val respostaGerente = text("resposta_gerente").nullable()
    val notasCozinhaChef = text("notas_cozinha_chef").nullable()
    val equipamentosRetornoJson = text("equipamentos_retorno_json").default("[]")
    val equipamentosRecolhidos = bool("equipamentos_recolhidos").default(false)
    val criadoPorCliente = bool("criado_por_cliente").default(true)
    val responsavelId = uuid("responsavel_id").nullable()
    val responsavelNome = varchar("responsavel_nome", 255).nullable()
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
    val updatedAt = timestamp("updated_at").defaultExpression(CurrentTimestamp)
}

// Line items (packages, add-on extras, bespoke items) per event
object HospitalityEventoItens : UUIDTable("hospitality_evento_itens") {
    val eventoId = uuid("evento_id").references(HospitalityEventos.id)
    val pacoteId = uuid("pacote_id").nullable()
    val tipo = varchar("tipo", 20).default("package") // package | extra | custom
    val nome = varchar("nome", 255)
    val quantidade = integer("quantidade").default(1)
    val precoUnitario = decimal("preco_unitario", 10, 2).default(BigDecimal.ZERO)
    val subtotal = decimal("subtotal", 12, 2).default(BigDecimal.ZERO)
    val observacao = text("observacao").nullable()
}

// Thread messages: client<->manager quote negotiation OR chef<->hospitality<->manager prep notes
object HospitalityMensagens : UUIDTable("hospitality_mensagens") {
    val eventoId = uuid("evento_id").references(HospitalityEventos.id)
    val canal = varchar("canal", 24).default("client_quote") // client_quote | internal_prep
    val autorTipo = varchar("autor_tipo", 24) // client | manager | chef | hospitality
    val autorNome = varchar("autor_nome", 255)
    val mensagem = text("mensagem")
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
}

