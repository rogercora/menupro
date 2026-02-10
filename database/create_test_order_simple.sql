-- Criar pedido de teste simples: Mesa 1, Cliente Roger, 1x Classic Burger

-- Inserir pedido
INSERT INTO pedidos (
    id, loja_id, numero_pedido, tipo, origem, mesa_id,
    cliente_nome, status, status_pagamento,
    subtotal_itens, taxa_servico_valor, desconto_valor, valor_total
)
SELECT 
    gen_random_uuid(),
    '00000000-0000-0000-0000-000000000001'::uuid,
    DEFAULT,
    'mesa'::tipo_pedido,
    'tablet_mesa'::origem_pedido,
    (SELECT id FROM mesas WHERE numero = 1 LIMIT 1),
    'Roger',
    'pendente'::status_pedido,
    'pendente'::status_pagamento,
    32.90,
    0.00,
    0.00,
    32.90
WHERE NOT EXISTS (
    SELECT 1 FROM pedidos 
    WHERE cliente_nome = 'Roger' 
    AND mesa_id = (SELECT id FROM mesas WHERE numero = 1 LIMIT 1)
    AND status = 'pendente'
);

-- Inserir item do pedido
INSERT INTO itens_pedido (
    id, pedido_id, produto_id, nome_produto, quantidade,
    variacoes_json, preco_unitario_base, preco_adicional_variacoes,
    preco_unitario_final, preco_total, status_item
)
SELECT 
    gen_random_uuid(),
    p.id,
    'b1000000-0000-0000-0000-000000000001'::uuid,
    'Classic Burger',
    1,
    '[]'::jsonb,
    32.90,
    0.00,
    32.90,
    32.90,
    'pendente'::status_pedido
FROM pedidos p
WHERE p.cliente_nome = 'Roger'
AND p.mesa_id = (SELECT id FROM mesas WHERE numero = 1 LIMIT 1)
AND p.status = 'pendente'
AND NOT EXISTS (
    SELECT 1 FROM itens_pedido ip
    WHERE ip.pedido_id = p.id
);

-- Atualizar mesa para ocupada
UPDATE mesas 
SET status = 'ocupada'::status_mesa
WHERE numero = 1;
