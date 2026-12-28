-- =====================================================
-- SISTEMA RESTAURANTE MESADIGITAL PRO - POSTGRESQL LOCAL
-- Versão: 1.0
-- Arquitetura: Servidor local na rede WiFi do restaurante
-- =====================================================

-- Habilitar extensões necessárias
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";
CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- =====================================================
-- 0. TABELA: ORGANIZAÇÕES / REDES (Multi-filial SaaS)
-- =====================================================
CREATE TABLE organizacoes (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    nome VARCHAR(255) NOT NULL,
    documento VARCHAR(40),
    email VARCHAR(255),
    telefone VARCHAR(30),
    ativa BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_organizacoes_ativa ON organizacoes(ativa);

-- =====================================================
-- 1. TABELA: LOJAS (Multi-tenancy desde o início)
-- =====================================================
CREATE TABLE lojas (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    organizacao_id UUID REFERENCES organizacoes(id) ON DELETE SET NULL,
    nome VARCHAR(255) NOT NULL,
    endereco TEXT,
    telefone VARCHAR(20),
    cnpj VARCHAR(18) UNIQUE,
    email VARCHAR(255),
    ativa BOOLEAN DEFAULT true,
    horario_abertura TIME,
    horario_fechamento TIME,
    dias_funcionamento INTEGER[] DEFAULT '{1,2,3,4,5,6}',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_lojas_ativa ON lojas(ativa);
CREATE INDEX idx_lojas_organizacao ON lojas(organizacao_id);

-- =====================================================
-- 2. TABELA: USUÁRIOS (7 perfis de acesso)
-- =====================================================
CREATE TYPE perfil_usuario AS ENUM (
    'cliente_mesa',
    'garcom',
    'cheff',
    'caixa',
    'gerente',
    'admin',
    'entregador',
    'super_admin',
    'admin_rede'
);

CREATE TABLE usuarios (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
    organizacao_id UUID REFERENCES organizacoes(id) ON DELETE SET NULL,
    email VARCHAR(255),
    nome VARCHAR(255) NOT NULL,
    perfil perfil_usuario NOT NULL,
    senha_hash VARCHAR(255),
    telefone VARCHAR(20),
    ativo BOOLEAN DEFAULT true,
    ultimo_acesso TIMESTAMP,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_usuario_loja_email UNIQUE (loja_id, email)
);

CREATE INDEX idx_usuarios_loja_perfil ON usuarios(loja_id, perfil);
CREATE INDEX idx_usuarios_organizacao ON usuarios(organizacao_id);
CREATE INDEX idx_usuarios_ativo ON usuarios(ativo);

-- =====================================================
-- 3. TABELA: MESAS
-- =====================================================
CREATE TYPE status_mesa AS ENUM ('livre', 'ocupada', 'reservada', 'conta_pedida', 'bloqueada', 'manutencao');

CREATE TABLE mesas (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
    numero INTEGER NOT NULL,
    status status_mesa DEFAULT 'livre',
    capacidade INTEGER DEFAULT 4,
    localizacao VARCHAR(50),
    qr_code_identificador VARCHAR(50) UNIQUE,
    ativa BOOLEAN DEFAULT true,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_mesa_loja_numero UNIQUE (loja_id, numero)
);

CREATE INDEX idx_mesas_loja_status ON mesas(loja_id, status);
CREATE INDEX idx_mesas_ativa ON mesas(ativa);

-- =====================================================
-- 4. TABELA: CLIENTES_MESA (Quem está sentado na mesa)
-- =====================================================
CREATE TABLE clientes_mesa (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
    mesa_id UUID NOT NULL REFERENCES mesas(id) ON DELETE CASCADE,
    nome_cliente VARCHAR(255) NOT NULL,
    telefone VARCHAR(20),
    email VARCHAR(255),
    entrada TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    saida TIMESTAMP,
    ativo BOOLEAN DEFAULT true,
    sessao_tablet_id VARCHAR(100),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_clientes_mesa_mesa_ativo ON clientes_mesa(mesa_id, ativo);
CREATE INDEX idx_clientes_mesa_loja ON clientes_mesa(loja_id);

-- =====================================================
-- 5. TABELA: CATEGORIAS DO CARDÁPIO
-- =====================================================
CREATE TABLE categorias (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
    nome VARCHAR(100) NOT NULL,
    descricao TEXT,
    ordem_exibicao INTEGER DEFAULT 0,
    imagem_url TEXT,
    ativa BOOLEAN DEFAULT true,
    disponivel_horario_inicio TIME,
    disponivel_horario_fim TIME,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_categorias_loja_ordem ON categorias(loja_id, ordem_exibicao);
CREATE INDEX idx_categorias_ativa ON categorias(ativa);

-- =====================================================
-- 6. TABELA: PRODUTOS
-- =====================================================
CREATE TABLE produtos (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
    categoria_id UUID REFERENCES categorias(id) ON DELETE SET NULL,
    nome VARCHAR(255) NOT NULL,
    descricao TEXT,
    preco_base DECIMAL(10,2) NOT NULL DEFAULT 0,
    preco_promocional DECIMAL(10,2),
    imagem_url TEXT,
    tempo_preparo_estimado INTEGER,
    disponivel BOOLEAN DEFAULT true,
    ativo BOOLEAN DEFAULT true,
    destaque BOOLEAN DEFAULT false,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_produtos_loja_categoria ON produtos(loja_id, categoria_id);
CREATE INDEX idx_produtos_ativo ON produtos(ativo);
CREATE INDEX idx_produtos_disponivel ON produtos(disponivel);

-- =====================================================
-- 7. TABELA: VARIAÇÕES DE PRODUTO
-- =====================================================
CREATE TYPE tipo_variacao AS ENUM ('radio', 'check', 'select');

CREATE TABLE variacoes (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    produto_id UUID NOT NULL REFERENCES produtos(id) ON DELETE CASCADE,
    nome_variacao VARCHAR(100) NOT NULL,
    tipo tipo_variacao NOT NULL,
    obrigatorio BOOLEAN DEFAULT false,
    ordem_exibicao INTEGER DEFAULT 0,
    ativa BOOLEAN DEFAULT true,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_variacoes_produto ON variacoes(produto_id);
CREATE INDEX idx_variacoes_ativa ON variacoes(ativa);

-- =====================================================
-- 8. TABELA: OPÇÕES DE VARIAÇÃO
-- =====================================================
CREATE TABLE opcoes_variacao (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    variacao_id UUID NOT NULL REFERENCES variacoes(id) ON DELETE CASCADE,
    nome_opcao VARCHAR(100) NOT NULL,
    descricao TEXT,
    preco_adicional DECIMAL(10,2) DEFAULT 0,
    ordem_exibicao INTEGER DEFAULT 0,
    disponivel BOOLEAN DEFAULT true,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_opcoes_variacao ON opcoes_variacao(variacao_id);
CREATE INDEX idx_opcoes_disponivel ON opcoes_variacao(disponivel);

-- =====================================================
-- 9. TABELA: PEDIDOS (Mesa e Delivery)
-- =====================================================
CREATE TYPE tipo_pedido AS ENUM ('mesa', 'delivery', 'para_levar');
CREATE TYPE origem_pedido AS ENUM ('tablet_mesa', 'tablet_garcom', 'ifood', 'uber_eats', 'whatsapp', 'site_proprio', 'telefone', 'balcao');
CREATE TYPE status_pedido AS ENUM ('pendente', 'em_preparo', 'pronto', 'em_entrega', 'entregue', 'cancelado');
CREATE TYPE status_pagamento AS ENUM ('pendente', 'pago', 'cancelado');

CREATE TABLE pedidos (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
    numero_pedido SERIAL,
    tipo tipo_pedido NOT NULL,
    origem origem_pedido NOT NULL,
    mesa_id UUID REFERENCES mesas(id),
    cliente_mesa_id UUID REFERENCES clientes_mesa(id),
    cliente_nome VARCHAR(255),
    cliente_telefone VARCHAR(20),
    cliente_endereco TEXT,
    status status_pedido DEFAULT 'pendente',
    prioridade INTEGER DEFAULT 0,
    hora_pedido TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    hora_inicio_preparo TIMESTAMP,
    hora_pronto TIMESTAMP,
    hora_saida_entrega TIMESTAMP,
    hora_entregue TIMESTAMP,
    subtotal_itens DECIMAL(10,2) NOT NULL DEFAULT 0,
    desconto_valor DECIMAL(10,2) DEFAULT 0,
    desconto_percentual DECIMAL(5,2) DEFAULT 0,
    taxa_servico_valor DECIMAL(10,2) DEFAULT 0,
    taxa_entrega DECIMAL(10,2) DEFAULT 0,
    valor_total DECIMAL(10,2) NOT NULL DEFAULT 0,
    observacoes_gerais TEXT,
    status_pagamento status_pagamento DEFAULT 'pendente',
    forma_pagamento VARCHAR(30),
    pago_em TIMESTAMP,
    motivo_cancelamento TEXT,
    cancelado_por UUID REFERENCES usuarios(id),
    garcom_responsavel_id UUID REFERENCES usuarios(id),
    cheff_responsavel_id UUID REFERENCES usuarios(id),
    entregador_id UUID,
    sincronizado_nuvem BOOLEAN DEFAULT false,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_pedidos_loja_status ON pedidos(loja_id, status);
CREATE INDEX idx_pedidos_mesa ON pedidos(mesa_id);
CREATE INDEX idx_pedidos_numero ON pedidos(numero_pedido);
CREATE INDEX idx_pedidos_data ON pedidos(hora_pedido);
CREATE INDEX idx_pedidos_origem ON pedidos(origem);

-- =====================================================
-- 10. TABELA: ITENS DO PEDIDO
-- =====================================================
CREATE TABLE itens_pedido (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    pedido_id UUID NOT NULL REFERENCES pedidos(id) ON DELETE CASCADE,
    produto_id UUID REFERENCES produtos(id),
    nome_produto VARCHAR(255) NOT NULL,
    quantidade INTEGER NOT NULL DEFAULT 1,
    variacoes_json JSONB DEFAULT '[]',
    preco_unitario_base DECIMAL(10,2) NOT NULL,
    preco_adicional_variacoes DECIMAL(10,2) DEFAULT 0,
    preco_unitario_final DECIMAL(10,2) NOT NULL,
    preco_total DECIMAL(10,2) NOT NULL,
    observacao_item TEXT,
    status_item status_pedido DEFAULT 'pendente',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_itens_pedido_pedido ON itens_pedido(pedido_id);
CREATE INDEX idx_itens_produto ON itens_pedido(produto_id);

-- =====================================================
-- 11. TABELA: FILA DA COZINHA
-- =====================================================
CREATE TYPE tipo_fila AS ENUM ('mesa', 'delivery', 'para_levar');
CREATE TYPE status_fila AS ENUM ('pendente', 'impresso', 'em_preparo', 'pronto', 'entregue');

CREATE TABLE fila_cozinha (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
    pedido_id UUID NOT NULL REFERENCES pedidos(id) ON DELETE CASCADE,
    item_id UUID NOT NULL REFERENCES itens_pedido(id) ON DELETE CASCADE,
    tipo_fila tipo_fila NOT NULL,
    status status_fila DEFAULT 'pendente',
    impresso BOOLEAN DEFAULT false,
    hora_impressao TIMESTAMP,
    copias_impressas INTEGER DEFAULT 0,
    hora_inicio_preparo TIMESTAMP,
    hora_pronto TIMESTAMP,
    tempo_preparo_real INTEGER,
    prioridade INTEGER DEFAULT 0,
    observacao_cozinha TEXT,
    notificado_garcom BOOLEAN DEFAULT false,
    hora_notificacao_garcom TIMESTAMP,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_fila_cozinha_loja_status ON fila_cozinha(loja_id, status);
CREATE INDEX idx_fila_cozinha_pedido ON fila_cozinha(pedido_id);
CREATE INDEX idx_fila_cozinha_tipo ON fila_cozinha(tipo_fila);

-- =====================================================
-- 12. TABELA: PAGAMENTOS (Split suportado)
-- =====================================================
CREATE TYPE forma_pagamento AS ENUM ('dinheiro', 'cartao_credito', 'cartao_debito', 'pix', 'pix_online', 'voucher', 'outro');
CREATE TYPE status_pagamento_transacao AS ENUM ('pendente', 'processando', 'confirmado', 'recusado', 'cancelado', 'estornado');

CREATE TABLE pagamentos (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
    pedido_id UUID NOT NULL REFERENCES pedidos(id) ON DELETE CASCADE,
    cliente_mesa_id UUID REFERENCES clientes_mesa(id),
    nome_pagador VARCHAR(255),
    forma forma_pagamento NOT NULL,
    valor DECIMAL(10,2) NOT NULL,
    gorjeta_incluida DECIMAL(10,2) DEFAULT 0,
    valor_total_cobrado DECIMAL(10,2) NOT NULL,
    status status_pagamento_transacao DEFAULT 'pendente',
    transacao_id_externo VARCHAR(255),
    qr_code_pix TEXT,
    url_pagamento_online TEXT,
    caixa_responsavel_id UUID REFERENCES usuarios(id),
    terminal VARCHAR(50),
    hora_solicitacao TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    hora_confirmacao TIMESTAMP,
    hora_cancelamento TIMESTAMP,
    sincronizado_nuvem BOOLEAN DEFAULT false,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_pagamentos_pedido ON pagamentos(pedido_id);
CREATE INDEX idx_pagamentos_status ON pagamentos(status);
CREATE INDEX idx_pagamentos_data ON pagamentos(hora_solicitacao);

-- =====================================================
-- 13. TABELA: RESERVAS DE MESAS
-- =====================================================
CREATE TYPE status_reserva AS ENUM ('confirmada', 'cancelada', 'concluida', 'nao_compareceu', 'em_andamento');

CREATE TABLE reservas (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
    mesa_id UUID REFERENCES mesas(id),
    nome_cliente VARCHAR(255) NOT NULL,
    telefone VARCHAR(20) NOT NULL,
    email VARCHAR(255),
    data_hora TIMESTAMP NOT NULL,
    quantidade_pessoas INTEGER NOT NULL,
    ocasiao VARCHAR(100),
    observacoes TEXT,
    status status_reserva DEFAULT 'confirmada',
    hora_chegada TIMESTAMP,
    hora_saida TIMESTAMP,
    criado_por UUID REFERENCES usuarios(id),
    cancelado_por UUID REFERENCES usuarios(id),
    motivo_cancelamento TEXT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_reservas_loja_data ON reservas(loja_id, data_hora);
CREATE INDEX idx_reservas_mesa ON reservas(mesa_id);
CREATE INDEX idx_reservas_status ON reservas(status);

-- =====================================================
-- 14. TABELA: GORJETAS (Pool entre garçons)
-- =====================================================
CREATE TABLE gorjetas (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
    data_referencia DATE NOT NULL,
    turno VARCHAR(20),
    valor_total_recebido DECIMAL(10,2) NOT NULL DEFAULT 0,
    quantidade_garcons INTEGER NOT NULL DEFAULT 0,
    valor_por_garcom DECIMAL(10,2) NOT NULL DEFAULT 0,
    distribuido BOOLEAN DEFAULT false,
    hora_distribuicao TIMESTAMP,
    distribuido_por UUID REFERENCES usuarios(id),
    garcons_turno_json JSONB DEFAULT '[]',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_gorjetas_loja_data_turno UNIQUE (loja_id, data_referencia, turno)
);

CREATE INDEX idx_gorjetas_loja_data ON gorjetas(loja_id, data_referencia);

-- =====================================================
-- 15. TABELA: ENTREGADORES
-- =====================================================
CREATE TABLE entregadores (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
    usuario_id UUID REFERENCES usuarios(id) ON DELETE SET NULL,
    nome VARCHAR(255) NOT NULL,
    telefone VARCHAR(20) NOT NULL,
    email VARCHAR(255),
    cpf VARCHAR(14),
    tipo_veiculo VARCHAR(20),
    placa_veiculo VARCHAR(10),
    cor_veiculo VARCHAR(20),
    cnh_numero VARCHAR(20),
    cnh_validade DATE,
    documento_url TEXT,
    ativo BOOLEAN DEFAULT true,
    disponivel BOOLEAN DEFAULT true,
    disponivel_desde TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    max_pedidos_simultaneos INTEGER NOT NULL DEFAULT 3,
    banco VARCHAR(100),
    agencia VARCHAR(10),
    conta VARCHAR(20),
    pix_chave VARCHAR(100),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_entregadores_loja_ativo ON entregadores(loja_id, ativo);
CREATE INDEX idx_entregadores_disponivel ON entregadores(disponivel);

-- =====================================================
-- 16. TABELA: ROTAS DE ENTREGA
-- =====================================================
CREATE TYPE status_rota AS ENUM ('aguardando', 'saiu_para_entrega', 'chegou_no_destino', 'retornando', 'concluida', 'cancelada');

CREATE TABLE rotas_entrega (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
    pedido_id UUID NOT NULL REFERENCES pedidos(id) ON DELETE CASCADE,
    entregador_id UUID REFERENCES entregadores(id),
    status status_rota DEFAULT 'aguardando',
    hora_saida TIMESTAMP,
    hora_chegada_destino TIMESTAMP,
    hora_retorno TIMESTAMP,
    hora_conclusao TIMESTAMP,
    endereco_entrega TEXT,
    distancia_km DECIMAL(6,2),
    tempo_estimado_minutos INTEGER,
    observacoes TEXT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- =====================================================
-- 17. TABELA: CONFIGURAÇÃO DE FIDELIDADE
-- =====================================================
CREATE TYPE tipo_regra_fidelidade AS ENUM ('valor_gasto', 'quantidade_pedidos', 'itens_especificos');

CREATE TABLE config_fidelidade (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE UNIQUE,
    ativo BOOLEAN DEFAULT false,
    ativado_em TIMESTAMP,
    ativado_por UUID REFERENCES usuarios(id),
    tipo_regra tipo_regra_fidelidade DEFAULT 'valor_gasto',
    taxa_conversao DECIMAL(10,4) DEFAULT 1.00,
    regras_resgate_json JSONB DEFAULT '[]',
    pontos_expiram_em_dias INTEGER DEFAULT 365,
    pontos_maximos_por_transacao INTEGER,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- =====================================================
-- 18. TABELA: PONTOS DO CLIENTE (Fidelidade)
-- =====================================================
CREATE TABLE pontos_cliente (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
    codigo_cartao VARCHAR(20),
    telefone VARCHAR(20),
    email VARCHAR(255),
    nome VARCHAR(255),
    saldo_pontos INTEGER DEFAULT 0,
    saldo_expirando_em INTEGER DEFAULT 0,
    historico_json JSONB DEFAULT '[]',
    total_pontos_ganhos INTEGER DEFAULT 0,
    total_pontos_usados INTEGER DEFAULT 0,
    ultima_atividade TIMESTAMP,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_pontos_cliente_loja_telefone UNIQUE (loja_id, telefone)
);

CREATE INDEX idx_pontos_cliente_loja ON pontos_cliente(loja_id);
CREATE INDEX idx_pontos_cliente_telefone ON pontos_cliente(telefone);
CREATE UNIQUE INDEX uq_pontos_cliente_loja_codigo ON pontos_cliente(loja_id, codigo_cartao) WHERE codigo_cartao IS NOT NULL;
CREATE INDEX idx_pontos_cliente_loja_email ON pontos_cliente(loja_id, LOWER(email)) WHERE email IS NOT NULL;

-- =====================================================
-- 19. TABELA: RESGATES DE FIDELIDADE
-- =====================================================
CREATE TABLE resgates_fidelidade (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
    cliente_id UUID NOT NULL REFERENCES pontos_cliente(id) ON DELETE CASCADE,
    pontos_utilizados INTEGER NOT NULL,
    recompensa_tipo VARCHAR(20),
    recompensa_descricao VARCHAR(255),
    valor_recompensa DECIMAL(10,2),
    status VARCHAR(20) DEFAULT 'concluido',
    utilizado_em_pedido_id UUID REFERENCES pedidos(id),
    atendente_id UUID REFERENCES usuarios(id),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- =====================================================
-- 20. TABELA: FEEDBACK DOS CLIENTES
-- =====================================================
CREATE TABLE feedback_pedido (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
    pedido_id UUID NOT NULL REFERENCES pedidos(id) ON DELETE CASCADE,
    nota INTEGER CHECK (nota >= 1 AND nota <= 5),
    comentario TEXT,
    detalhes_json JSONB DEFAULT '{}',
    cliente_nome VARCHAR(255),
    cliente_telefone VARCHAR(20),
    respondido BOOLEAN DEFAULT false,
    resposta_texto TEXT,
    respondido_por UUID REFERENCES usuarios(id),
    hora_resposta TIMESTAMP,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_feedback_pedido ON feedback_pedido(pedido_id);
CREATE INDEX idx_feedback_nota ON feedback_pedido(nota);

-- =====================================================
-- 21. TABELA: ALERTAS DE SEGURANÇA (Kiosk Mode)
-- =====================================================
CREATE TYPE tipo_alerta_seguranca AS ENUM (
    'tentativa_sair_app',
    'botao_hardware_pressionado',
    'perdeu_foco_tela',
    'tentativa_desligar',
    'movimento_suspeito',
    'tablet_destamperado'
);

CREATE TYPE nivel_alerta AS ENUM ('aviso', 'atencao', 'critico', 'emergencia');

CREATE TABLE alertas_seguranca (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
    mesa_id UUID REFERENCES mesas(id),
    tablet_id VARCHAR(100),
    tipo tipo_alerta_seguranca NOT NULL,
    nivel nivel_alerta NOT NULL DEFAULT 'aviso',
    descricao TEXT,
    tentativas_acumuladas INTEGER DEFAULT 1,
    visto_por UUID REFERENCES usuarios(id),
    hora_visto TIMESTAMP,
    acao_tomada TEXT,
    notificado_garcom BOOLEAN DEFAULT false,
    notificado_gerente BOOLEAN DEFAULT false,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_alertas_loja_nivel ON alertas_seguranca(loja_id, nivel);
CREATE INDEX idx_alertas_mesa ON alertas_seguranca(mesa_id);
CREATE INDEX idx_alertas_nao_vistos ON alertas_seguranca(visto_por) WHERE visto_por IS NULL;

-- =====================================================
-- 22. TABELA: AUDITORIA (Logs importantes)
-- =====================================================
CREATE TYPE tipo_auditoria AS ENUM ('insert', 'update', 'delete', 'login', 'logout', 'erro', 'alerta');

CREATE TABLE auditoria (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
    tipo tipo_auditoria NOT NULL,
    tabela_afetada VARCHAR(50),
    registro_id UUID,
    usuario_id UUID REFERENCES usuarios(id),
    usuario_nome VARCHAR(255),
    perfil_usuario perfil_usuario,
    dados_anteriores_json JSONB,
    dados_novos_json JSONB,
    ip_address INET,
    user_agent TEXT,
    descricao TEXT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_auditoria_loja_data ON auditoria(loja_id, created_at);
CREATE INDEX idx_auditoria_tipo ON auditoria(tipo);
CREATE INDEX idx_auditoria_usuario ON auditoria(usuario_id);

-- =====================================================
-- 23. TABELA: CONFIGURAÇÕES DO SISTEMA
-- =====================================================
CREATE TABLE configuracoes_sistema (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE UNIQUE,
    nome_estabelecimento VARCHAR(255),
    mensagem_rodape_ticket VARCHAR(255),
    tempo_maximo_preparo_alerta INTEGER DEFAULT 30,
    tempo_maximo_mesa_ocupada_alerta INTEGER DEFAULT 120,
    pedido_minimo_delivery DECIMAL(10,2) DEFAULT 0,
    tentativas_antes_alerta_garcom INTEGER DEFAULT 2,
    tentativas_antes_alerta_gerente INTEGER DEFAULT 4,
    mensagem_bloqueio_cliente VARCHAR(500) DEFAULT 'Mesa monitorada para sua segurança. Garçom a caminho.',
    permite_desconto_maximo_percentual DECIMAL(5,2) DEFAULT 20.00,
    gorjeta_padrao_sugerida INTEGER DEFAULT 10,
    integracoes_json JSONB DEFAULT '{}',
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_por UUID REFERENCES usuarios(id)
);

-- =====================================================
-- 24. TABELA: EXPEDIENTES (Fechamento de Dia / Turno)
-- =====================================================
CREATE TABLE IF NOT EXISTS expedientes (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
    data_referencia DATE NOT NULL DEFAULT CURRENT_DATE,
    aberto_em TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    encerrado_em TIMESTAMP,
    aberto_por UUID REFERENCES usuarios(id),
    encerrado_por UUID REFERENCES usuarios(id),
    total_pedidos INTEGER NOT NULL DEFAULT 0,
    faturamento_total DECIMAL(10,2) NOT NULL DEFAULT 0,
    gorjetas_total DECIMAL(10,2) NOT NULL DEFAULT 0,
    pendencias_no_fechamento INTEGER NOT NULL DEFAULT 0,
    observacao TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_expedientes_loja_aberto ON expedientes(loja_id, aberto_em DESC);

-- =====================================================
-- 25. TABELA: CLIENTES_DELIVERY (Cadastro & autopreenchimento)
-- =====================================================
CREATE TABLE IF NOT EXISTS clientes_delivery (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
    telefone VARCHAR(30) NOT NULL,
    telefone_normalizado VARCHAR(20) NOT NULL,
    nome VARCHAR(255) NOT NULL,
    cep VARCHAR(20),
    rua VARCHAR(255) NOT NULL,
    numero VARCHAR(30) NOT NULL,
    bairro VARCHAR(120),
    complemento VARCHAR(150),
    referencia VARCHAR(255),
    ultimo_pedido_em TIMESTAMP,
    total_pedidos INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_clientes_delivery_loja_tel UNIQUE (loja_id, telefone_normalizado)
);

CREATE INDEX IF NOT EXISTS idx_clientes_delivery_loja_nome ON clientes_delivery(loja_id, nome);

-- Refresh tokens table (revocable sessions, SHA-256 hash stored only)
CREATE TABLE IF NOT EXISTS sessoes_refresh (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    usuario_id UUID NOT NULL REFERENCES usuarios(id) ON DELETE CASCADE,
    loja_id UUID NOT NULL REFERENCES lojas(id) ON DELETE CASCADE,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    revogado BOOLEAN NOT NULL DEFAULT false,
    expira_em TIMESTAMP NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_sessoes_refresh_usuario ON sessoes_refresh(usuario_id, revogado);

-- =====================================================
-- FUNÇÕES E TRIGGERS
-- =====================================================

-- Função para atualizar updated_at automaticamente
CREATE OR REPLACE FUNCTION update_updated_at_column()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = CURRENT_TIMESTAMP;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- Aplicar triggers
CREATE TRIGGER update_lojas_updated_at BEFORE UPDATE ON lojas FOR EACH ROW EXECUTE FUNCTION update_updated_at_column();
CREATE TRIGGER update_usuarios_updated_at BEFORE UPDATE ON usuarios FOR EACH ROW EXECUTE FUNCTION update_updated_at_column();
CREATE TRIGGER update_categorias_updated_at BEFORE UPDATE ON categorias FOR EACH ROW EXECUTE FUNCTION update_updated_at_column();
CREATE TRIGGER update_produtos_updated_at BEFORE UPDATE ON produtos FOR EACH ROW EXECUTE FUNCTION update_updated_at_column();
CREATE TRIGGER update_pedidos_updated_at BEFORE UPDATE ON pedidos FOR EACH ROW EXECUTE FUNCTION update_updated_at_column();
CREATE TRIGGER update_reservas_updated_at BEFORE UPDATE ON reservas FOR EACH ROW EXECUTE FUNCTION update_updated_at_column();
CREATE TRIGGER update_config_fidelidade_updated_at BEFORE UPDATE ON config_fidelidade FOR EACH ROW EXECUTE FUNCTION update_updated_at_column();
CREATE TRIGGER update_pontos_cliente_updated_at BEFORE UPDATE ON pontos_cliente FOR EACH ROW EXECUTE FUNCTION update_updated_at_column();

-- Função para calcular valor total do pedido
CREATE OR REPLACE FUNCTION calcular_total_pedido()
RETURNS TRIGGER AS $$
BEGIN
    NEW.valor_total = 
        COALESCE(NEW.subtotal_itens, 0) 
        - COALESCE(NEW.desconto_valor, 0) 
        + COALESCE(NEW.taxa_servico_valor, 0) 
        + COALESCE(NEW.taxa_entrega, 0);
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_calcular_total_pedido
BEFORE INSERT OR UPDATE ON pedidos
FOR EACH ROW
EXECUTE FUNCTION calcular_total_pedido();

-- Função para notificar via PostgreSQL LISTEN/NOTIFY
CREATE OR REPLACE FUNCTION notify_novo_pedido()
RETURNS TRIGGER AS $$
BEGIN
    PERFORM pg_notify('novo_pedido', json_build_object(
        'pedido_id', NEW.id,
        'mesa_id', NEW.mesa_id,
        'tipo', NEW.tipo,
        'status', NEW.status
    )::text);
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_notify_novo_pedido
AFTER INSERT ON pedidos
FOR EACH ROW
EXECUTE FUNCTION notify_novo_pedido();

-- =====================================================
-- DADOS INICIAIS (SEED)
-- =====================================================
-- Os dados iniciais (loja, categorias, produtos, mesas,
-- configurações e os 6 usuários demo com hash BCrypt $2a$)
-- foram centralizados em database/seed.sql.
-- Execute database/seed.sql após este script.
-- =====================================================
-- FIM DO SCRIPT
-- =====================================================
