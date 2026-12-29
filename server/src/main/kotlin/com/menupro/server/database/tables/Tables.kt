package com.menupro.server.database.tables

import com.menupro.server.database.pgEnum
import com.menupro.server.database.pgJsonb
import org.jetbrains.exposed.dao.id.UUIDTable
import org.jetbrains.exposed.sql.javatime.CurrentTimestamp
import org.jetbrains.exposed.sql.javatime.date
import org.jetbrains.exposed.sql.javatime.timestamp
import java.math.BigDecimal

// Categorias table
object Categorias : UUIDTable("categorias") {
    val lojaId = uuid("loja_id")
    val nome = varchar("nome", 100)
    val descricao = text("descricao").nullable()
    val ordemExibicao = integer("ordem_exibicao").default(0)
    val imagemUrl = text("imagem_url").nullable()
    val ativa = bool("ativa").default(true)
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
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
    val codigoBarras = varchar("codigo_barras", 64).nullable()
    val atalhoCaixa = bool("atalho_caixa").default(false)
    val corBotaoCaixa = varchar("cor_botao_caixa", 16).nullable()
    val ordemCaixa = integer("ordem_caixa").default(0)
    val enviarCozinha = bool("enviar_cozinha").default(true)
    val ingredientes = text("ingredientes").nullable()
    val ingredientesRemoviveis = text("ingredientes_removiveis").default("[]")
    val alergenos = text("alergenos").default("[]")
    val tagsDieta = text("tags_dieta").default("[]")
    val calorias = integer("calorias").nullable()
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
}

// Mesas table
object Mesas : UUIDTable("mesas") {
    val lojaId = uuid("loja_id")
    val numero = integer("numero")
    val status = pgEnum("status", "status_mesa").default("livre")
    val capacidade = integer("capacidade").default(4)
    val localizacao = varchar("localizacao", 50).nullable()
    val qrCodeIdentificador = varchar("qr_code_identificador", 50).nullable()
    val ativa = bool("ativa").default(true)
}

// Pedidos table
object Pedidos : UUIDTable("pedidos") {
    val lojaId = uuid("loja_id")
    val numeroPedido = integer("numero_pedido").autoIncrement()
    val tipo = pgEnum("tipo", "tipo_pedido") // mesa, delivery, para_levar
    val origem = pgEnum("origem", "origem_pedido") // tablet_mesa, tablet_garcom, etc.
    val mesaId = uuid("mesa_id").nullable()
    val clienteNome = varchar("cliente_nome", 255).nullable()
    val clienteTelefone = varchar("cliente_telefone", 20).nullable()
    val clienteEndereco = text("cliente_endereco").nullable()
    val status = pgEnum("status", "status_pedido").default("pendente")
    val prioridade = integer("prioridade").default(0)
    val horaPedido = timestamp("hora_pedido").defaultExpression(CurrentTimestamp)
    val horaInicioPreparo = timestamp("hora_inicio_preparo").nullable()
    val horaPronto = timestamp("hora_pronto").nullable()
    val horaSaidaEntrega = timestamp("hora_saida_entrega").nullable()
    val horaEntregue = timestamp("hora_entregue").nullable()
    val subtotalItens = decimal("subtotal_itens", 10, 2)
    val descontoValor = decimal("desconto_valor", 10, 2).default(BigDecimal.ZERO)
    val descontoPercentual = decimal("desconto_percentual", 5, 2).default(BigDecimal.ZERO)
    val taxaServicoValor = decimal("taxa_servico_valor", 10, 2).default(BigDecimal.ZERO)
    val taxaEntrega = decimal("taxa_entrega", 10, 2).default(BigDecimal.ZERO)
    val valorTotal = decimal("valor_total", 10, 2)
    val observacoesGerais = text("observacoes_gerais").nullable()
    val motivoCancelamento = text("motivo_cancelamento").nullable()
    val statusPagamento = pgEnum("status_pagamento", "status_pagamento").default("pendente")
    val formaPagamento = varchar("forma_pagamento", 30).nullable()
    val pagoEm = timestamp("pago_em").nullable()
    val canceladoPor = uuid("cancelado_por").nullable()
    val garcomResponsavelId = uuid("garcom_responsavel_id").nullable()
    val cheffResponsavelId = uuid("cheff_responsavel_id").nullable()
    val entregadorId = uuid("entregador_id").nullable()
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
}

// Itens do Pedido table
object ItensPedido : UUIDTable("itens_pedido") {
    val pedidoId = uuid("pedido_id").references(Pedidos.id)
    val produtoId = uuid("produto_id").nullable()
    val nomeProduto = varchar("nome_produto", 255)
    val quantidade = integer("quantidade").default(1)
    val variacoesJson = pgJsonb("variacoes_json").default("[]")
    val precoUnitarioBase = decimal("preco_unitario_base", 10, 2)
    val precoAdicionalVariacoes = decimal("preco_adicional_variacoes", 10, 2).default(BigDecimal.ZERO)
    val precoUnitarioFinal = decimal("preco_unitario_final", 10, 2)
    val precoTotal = decimal("preco_total", 10, 2)
    val observacaoItem = text("observacao_item").nullable()
    val statusItem = pgEnum("status_item", "status_pedido").default("pendente")
    val enviarCozinha = bool("enviar_cozinha").default(true)
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
}

// Fila Cozinha table
object FilaCozinha : UUIDTable("fila_cozinha") {
    val lojaId = uuid("loja_id")
    val pedidoId = uuid("pedido_id").references(Pedidos.id)
    val itemId = uuid("item_id").references(ItensPedido.id)
    val tipoFila = pgEnum("tipo_fila", "tipo_fila") // mesa, delivery, para_levar
    val status = pgEnum("status", "status_fila").default("pendente")
    val impresso = bool("impresso").default(false)
    val horaInicioPreparo = timestamp("hora_inicio_preparo").nullable()
    val horaPronto = timestamp("hora_pronto").nullable()
    val prioridade = integer("prioridade").default(0)
    val notificadoGarcom = bool("notificado_garcom").default(false)
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
}

// Variacoes table
object Variacoes : UUIDTable("variacoes") {
    val produtoId = uuid("produto_id").references(Produtos.id)
    val nomeVariacao = varchar("nome_variacao", 100)
    val tipo = pgEnum("tipo", "tipo_variacao") // radio, check, select
    val obrigatorio = bool("obrigatorio").default(false)
    val ordemExibicao = integer("ordem_exibicao").default(0)
    val ativa = bool("ativa").default(true)
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
}

// Opcoes de Variacao table
object OpcoesVariacao : UUIDTable("opcoes_variacao") {
    val variacaoId = uuid("variacao_id").references(Variacoes.id)
    val nomeOpcao = varchar("nome_opcao", 100)
    val descricao = text("descricao").nullable()
    val precoAdicional = decimal("preco_adicional", 10, 2).default(BigDecimal.ZERO)
    val ordemExibicao = integer("ordem_exibicao").default(0)
    val disponivel = bool("disponivel").default(true)
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
}

// Pagamentos table (split / multiple payments supported)
object Pagamentos : UUIDTable("pagamentos") {
    val lojaId = uuid("loja_id")
    val pedidoId = uuid("pedido_id").references(Pedidos.id)
    val nomePagador = varchar("nome_pagador", 255).nullable()
    val forma = pgEnum("forma", "forma_pagamento") // dinheiro, cartao_credito, cartao_debito, pix, pix_online, voucher, outro
    val valor = decimal("valor", 10, 2)
    val gorjetaIncluida = decimal("gorjeta_incluida", 10, 2).default(BigDecimal.ZERO)
    val valorTotalCobrado = decimal("valor_total_cobrado", 10, 2)
    val status = pgEnum("status", "status_pagamento_transacao").default("pendente")
    val caixaResponsavelId = uuid("caixa_responsavel_id").nullable()
    val horaSolicitacao = timestamp("hora_solicitacao").defaultExpression(CurrentTimestamp)
    val horaConfirmacao = timestamp("hora_confirmacao").nullable()
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
}

// Gorjetas table (daily tip pool)
object Gorjetas : UUIDTable("gorjetas") {
    val lojaId = uuid("loja_id")
    val dataReferencia = date("data_referencia")
    val turno = varchar("turno", 20).nullable()
    val valorTotalRecebido = decimal("valor_total_recebido", 10, 2).default(BigDecimal.ZERO)
    val quantidadeGarcons = integer("quantidade_garcons").default(0)
    val valorPorGarcom = decimal("valor_por_garcom", 10, 2).default(BigDecimal.ZERO)
    val distribuido = bool("distribuido").default(false)
    val horaDistribuicao = timestamp("hora_distribuicao").nullable()
    val distribuidoPor = uuid("distribuido_por").nullable()
    val garconsTurnoJson = pgJsonb("garcons_turno_json").default("[]")
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
}

// Feedback Pedido table
object FeedbackPedido : UUIDTable("feedback_pedido") {
    val lojaId = uuid("loja_id")
    val pedidoId = uuid("pedido_id").references(Pedidos.id)
    val nota = integer("nota")
    val comentario = text("comentario").nullable()
    val detalhesJson = pgJsonb("detalhes_json").default("{}")
    val clienteNome = varchar("cliente_nome", 255).nullable()
    val clienteTelefone = varchar("cliente_telefone", 20).nullable()
    val respondido = bool("respondido").default(false)
    val respostaTexto = text("resposta_texto").nullable()
    val respondidoPor = uuid("respondido_por").nullable()
    val horaResposta = timestamp("hora_resposta").nullable()
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
}

// Organizacoes table (multi-branch networks / franchises)
object Organizacoes : UUIDTable("organizacoes") {
    val nome = varchar("nome", 255)
    val documento = varchar("documento", 40).nullable()
    val email = varchar("email", 255).nullable()
    val telefone = varchar("telefone", 30).nullable()
    val pais = varchar("pais", 8).default("BR")
    val ativa = bool("ativa").default(true)
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
    val updatedAt = timestamp("updated_at").defaultExpression(CurrentTimestamp)
}

// Lojas table (multi-tenant stores)
object Lojas : UUIDTable("lojas") {
    val organizacaoId = uuid("organizacao_id").nullable()
    val nome = varchar("nome", 255)
    val endereco = text("endereco").nullable()
    val telefone = varchar("telefone", 20).nullable()
    val email = varchar("email", 255).nullable()
    val ativa = bool("ativa").default(true)
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
    val updatedAt = timestamp("updated_at").defaultExpression(CurrentTimestamp)
}

// Configuracoes Sistema table
object ConfiguracoesSistema : UUIDTable("configuracoes_sistema") {
    val lojaId = uuid("loja_id")
    val nomeEstabelecimento = varchar("nome_estabelecimento", 255).nullable()
    val mensagemRodapeTicket = varchar("mensagem_rodape_ticket", 255).nullable()
    val tentativasAntesAlertaGarcom = integer("tentativas_antes_alerta_garcom").default(2)
    val tentativasAntesAlertaGerente = integer("tentativas_antes_alerta_gerente").default(4)
    val mensagemBloqueioCliente = varchar("mensagem_bloqueio_cliente", 500).nullable()
    val permiteDescontoMaximoPercentual = decimal("permite_desconto_maximo_percentual", 5, 2).default(BigDecimal("20.00"))
    val gorjetaPadraoSugerida = integer("gorjeta_padrao_sugerida").default(10)
    val integracoesJson = pgJsonb("integracoes_json").default("{}")
    val updatedAt = timestamp("updated_at").defaultExpression(CurrentTimestamp)
    val updatedPor = uuid("updated_por").nullable()
}

// Alertas Seguranca table (Kiosk Mode tamper & exit attempts)
object AlertasSeguranca : UUIDTable("alertas_seguranca") {
    val lojaId = uuid("loja_id")
    val mesaId = uuid("mesa_id").nullable()
    val tabletId = varchar("tablet_id", 100).nullable()
    val tipo = pgEnum("tipo", "tipo_alerta_seguranca")
    val nivel = pgEnum("nivel", "nivel_alerta").default("aviso")
    val descricao = text("descricao").nullable()
    val tentativasAcumuladas = integer("tentativas_acumuladas").default(1)
    val vistoPor = uuid("visto_por").nullable()
    val horaVisto = timestamp("hora_visto").nullable()
    val acaoTomada = text("acao_tomada").nullable()
    val notificadoGarcom = bool("notificado_garcom").default(false)
    val notificadoGerente = bool("notificado_gerente").default(false)
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
}

// Reservas table (table reservations)
object Reservas : UUIDTable("reservas") {
    val lojaId = uuid("loja_id")
    val mesaId = uuid("mesa_id").nullable()
    val nomeCliente = varchar("nome_cliente", 255)
    val telefone = varchar("telefone", 20)
    val email = varchar("email", 255).nullable()
    val dataHora = timestamp("data_hora")
    val quantidadePessoas = integer("quantidade_pessoas")
    val ocasiao = varchar("ocasiao", 100).nullable()
    val observacoes = text("observacoes").nullable()
    val status = pgEnum("status", "status_reserva").default("confirmada")
    val horaChegada = timestamp("hora_chegada").nullable()
    val horaSaida = timestamp("hora_saida").nullable()
    val criadoPor = uuid("criado_por").nullable()
    val canceladoPor = uuid("cancelado_por").nullable()
    val motivoCancelamento = text("motivo_cancelamento").nullable()
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
    val updatedAt = timestamp("updated_at").defaultExpression(CurrentTimestamp)
}

// Entregadores table (couriers)
object Entregadores : UUIDTable("entregadores") {
    val lojaId = uuid("loja_id")
    val usuarioId = uuid("usuario_id").nullable()
    val nome = varchar("nome", 255)
    val telefone = varchar("telefone", 20)
    val email = varchar("email", 255).nullable()
    val cpf = varchar("cpf", 14).nullable()
    val tipoVeiculo = varchar("tipo_veiculo", 20).nullable()
    val placaVeiculo = varchar("placa_veiculo", 10).nullable()
    val corVeiculo = varchar("cor_veiculo", 20).nullable()
    val ativo = bool("ativo").default(true)
    val disponivel = bool("disponivel").default(true)
    val disponivelDesde = timestamp("disponivel_desde").defaultExpression(CurrentTimestamp)
    val maxPedidosSimultaneos = integer("max_pedidos_simultaneos").default(3)
    val pixChave = varchar("pix_chave", 100).nullable()
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
    val updatedAt = timestamp("updated_at").defaultExpression(CurrentTimestamp)
}

// Rotas Entrega table (delivery dispatch & tracking)
object RotasEntrega : UUIDTable("rotas_entrega") {
    val lojaId = uuid("loja_id")
    val pedidoId = uuid("pedido_id").references(Pedidos.id)
    val entregadorId = uuid("entregador_id").nullable()
    val status = pgEnum("status", "status_rota").default("aguardando")
    val horaSaida = timestamp("hora_saida").nullable()
    val horaChegadaDestino = timestamp("hora_chegada_destino").nullable()
    val horaRetorno = timestamp("hora_retorno").nullable()
    val horaConclusao = timestamp("hora_conclusao").nullable()
    val enderecoEntrega = text("endereco_entrega").nullable()
    val distanciaKm = decimal("distancia_km", 6, 2).nullable()
    val tempoEstimadoMinutos = integer("tempo_estimado_minutos").nullable()
    val observacoes = text("observacoes").nullable()
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
}

// Expedientes table (business-day / shift rollover & closing)
object Expedientes : UUIDTable("expedientes") {
    val lojaId = uuid("loja_id")
    val dataReferencia = date("data_referencia")
    val abertoEm = timestamp("aberto_em").defaultExpression(CurrentTimestamp)
    val encerradoEm = timestamp("encerrado_em").nullable()
    val abertoPor = uuid("aberto_por").nullable()
    val encerradoPor = uuid("encerrado_por").nullable()
    val totalPedidos = integer("total_pedidos").default(0)
    val faturamentoTotal = decimal("faturamento_total", 10, 2).default(BigDecimal.ZERO)
    val gorjetasTotal = decimal("gorjetas_total", 10, 2).default(BigDecimal.ZERO)
    val pendenciasNoFechamento = integer("pendencias_no_fechamento").default(0)
    val observacao = text("observacao").nullable()
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
}

// Clientes Delivery table (saved customers & structured addresses for fast lookup)
object ClientesDelivery : UUIDTable("clientes_delivery") {
    val lojaId = uuid("loja_id")
    val telefone = varchar("telefone", 30)
    val telefoneNormalizado = varchar("telefone_normalizado", 20)
    val nome = varchar("nome", 255)
    val cep = varchar("cep", 20).nullable()
    val rua = varchar("rua", 255)
    val numero = varchar("numero", 30)
    val bairro = varchar("bairro", 120).nullable()
    val complemento = varchar("complemento", 150).nullable()
    val referencia = varchar("referencia", 255).nullable()
    val ultimoPedidoEm = timestamp("ultimo_pedido_em").nullable()
    val totalPedidos = integer("total_pedidos").default(0)
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
    val updatedAt = timestamp("updated_at").defaultExpression(CurrentTimestamp)
}

// Auditoria table (security / operational logs)
object Auditoria : UUIDTable("auditoria") {
    val lojaId = uuid("loja_id")
    val tipo = pgEnum("tipo", "tipo_auditoria")
    val tabelaAfetada = varchar("tabela_afetada", 50).nullable()
    val registroId = uuid("registro_id").nullable()
    val usuarioId = uuid("usuario_id").nullable()
    val usuarioNome = varchar("usuario_nome", 255).nullable()
    val perfilUsuario = pgEnum("perfil_usuario", "perfil_usuario").nullable()
    val descricao = text("descricao").nullable()
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
}

// Config Fidelidade table (per-store loyalty program rules)
object ConfigFidelidade : UUIDTable("config_fidelidade") {
    val lojaId = uuid("loja_id")
    val ativo = bool("ativo").default(false)
    val ativadoEm = timestamp("ativado_em").nullable()
    val ativadoPor = uuid("ativado_por").nullable()
    val tipoRegra = pgEnum("tipo_regra", "tipo_regra_fidelidade").default("valor_gasto")
    val taxaConversao = decimal("taxa_conversao", 10, 4).default(BigDecimal("1.0000"))
    val regrasResgateJson = pgJsonb("regras_resgate_json").default("[]")
    val pontosExpiramEmDias = integer("pontos_expiram_em_dias").default(365)
    val pontosMaximosPorTransacao = integer("pontos_maximos_por_transacao").nullable()
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
    val updatedAt = timestamp("updated_at").defaultExpression(CurrentTimestamp)
}

// Pontos Cliente table (privacy-first loyalty wallet: anonymous card code + optional phone/email)
object PontosCliente : UUIDTable("pontos_cliente") {
    val lojaId = uuid("loja_id")
    val codigoCartao = varchar("codigo_cartao", 20).nullable()
    val telefone = varchar("telefone", 20).nullable()
    val email = varchar("email", 255).nullable()
    val nome = varchar("nome", 255).nullable()
    val saldoPontos = integer("saldo_pontos").default(0)
    val saldoExpirandoEm = integer("saldo_expirando_em").default(0)
    val historicoJson = pgJsonb("historico_json").default("[]")
    val totalPontosGanhos = integer("total_pontos_ganhos").default(0)
    val totalPontosUsados = integer("total_pontos_usados").default(0)
    val ultimaAtividade = timestamp("ultima_atividade").nullable()
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
    val updatedAt = timestamp("updated_at").defaultExpression(CurrentTimestamp)
}

// Resgates Fidelidade table (redemption history)
object ResgatesFidelidade : UUIDTable("resgates_fidelidade") {
    val lojaId = uuid("loja_id")
    val clienteId = uuid("cliente_id").references(PontosCliente.id)
    val pontosUtilizados = integer("pontos_utilizados")
    val recompensaTipo = varchar("recompensa_tipo", 20).nullable()
    val recompensaDescricao = varchar("recompensa_descricao", 255).nullable()
    val valorRecompensa = decimal("valor_recompensa", 10, 2).nullable()
    val status = varchar("status", 20).default("concluido")
    val utilizadoEmPedidoId = uuid("utilizado_em_pedido_id").nullable()
    val atendenteId = uuid("atendente_id").nullable()
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
}

// Sessoes Refresh table (revocable refresh tokens, SHA-256 hashed)
object SessoesRefresh : UUIDTable("sessoes_refresh") {
    val usuarioId = uuid("usuario_id")
    val lojaId = uuid("loja_id")
    val perfilSessao = varchar("perfil_sessao", 30).nullable()
    val tokenHash = varchar("token_hash", 64)
    val revogado = bool("revogado").default(false)
    val expiraEm = timestamp("expira_em")
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
}
