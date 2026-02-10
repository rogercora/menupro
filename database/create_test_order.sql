-- Criar pedido de teste: Mesa 1, Cliente Roger, 1x Classic Burger
-- Status: pendente (como era antes)

INSERT INTO pedidos (
    id, loja_id, numero_pedido, tipo, origem, mesa_id,
    cliente_nome, cliente_telefone, status, status_pagamento,
    subtotal_itens, taxa_servico_valor, desconto_valor, valor_total,
    observacoes_gerais
)
SELECT 
    gen_random_uuid(),
    '00000000-0000-0000-0000-000000000001'::uuid,
    DEFAULT,
    'mesa'::tipo_pedido,
    'tablet_mesa'::origem_pedido,
    (SELECT id FROM mesas WHERE numero = 1 LIMIT 1),
    'Roger',
    NULL,
    'pendente'::status_pedido,
    'pendente'::status_pagamento,
    32.90,
    0.00,
    0.00,
    32.90,
    NULL
WHERE NOT EXISTS (
    SELECT 1 FROM pedidos 
    WHERE cliente_nome = 'Roger' 
    AND mesa_id = (SELECT id FROM mesas WHERE numero = 1 LIMIT 1)
    AND status = 'pendente'
)
RETURNING id;

-- Inserir item do pedido (Classic Burger)
INSERT INTO itens_pedido (
    id, pedido_id, produto_id, nome_produto, quantidade,
    variacoes_json, preco_unitario_base, preco_adicional_variacoes,
    preco_unitario_final, preco_total, observacao_item, status_item
)
SELECT 
    gen_random_uuid(),
    (SELECT id FROM pedidos 
     WHERE cliente_nome = 'Roger' 
     AND mesa_id = (SELECT id FROM mesas WHERE numero = 1 LIMIT 1)
     AND status = 'pendente'
     ORDER BY hora_pedido DESC LIMIT 1),
    'b1000000-0000-0000-0000-000000000001'::uuid,
    'Classic Burger',
    1,
    '[]'::jsonb,
    32.90,
    0.00,
    32.90,
    32.90,
    NULL,
    'pendente'::status_pedido
WHERE EXISTS (
    SELECT 1 FROM pedidos 
    WHERE cliente_nome = 'Roger' 
    AND mesa_id = (SELECT id FROM mesas WHERE numero = 1 LIMIT 1)
    AND status = 'pendente'
)
AND NOT EXISTS (
    SELECT 1 FROM itens_pedido ip
    INNER JOIN pedidos p ON ip.pedido_id = p.id
    WHERE p.cliente_nome = 'Roger'
    AND p.mesa_id = (SELECT id FROM mesas WHERE numero = 1 LIMIT 1)
    AND p.status = 'pendente'
    AND ip.nome_produto = 'Classic Burger'
);

-- Atualizar mesa 1 para ocupada
UPDATE mesas 
SET status = 'ocupada'::status_mesa
WHERE numero = 1
AND EXISTS (
    SELECT 1 FROM pedidos 
    WHERE mesa_id = mesas.id 
    AND status IN ('pendente', 'em_preparo', 'pronto', 'em_entrega', 'entregue')
);
