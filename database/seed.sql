-- Seed data for MesaDigital Pro - Matching actual schema

-- Insert default loja
INSERT INTO lojas (id, nome, endereco, telefone)
VALUES (
    '00000000-0000-0000-0000-000000000001',
    'Restaurante MesaDigital',
    'Rua Principal, 100',
    '(11) 99999-9999'
) ON CONFLICT (id) DO NOTHING;

-- Insert categories (matching schema: id, loja_id, nome, descricao, ordem_exibicao, imagem_url, ativa)
INSERT INTO categorias (id, loja_id, nome, descricao, ordem_exibicao, imagem_url, ativa) VALUES
('a1000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001', 'Hamburguers', 'Deliciosos hamburguers artesanais', 1, 'https://images.unsplash.com/photo-1568901346375-23c9450c58cd?w=200', true),
('a2000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000001', 'Acompanhamentos', 'Batatas, onion rings e mais', 2, 'https://images.unsplash.com/photo-1573080496219-bb080dd4f877?w=200', true),
('a3000000-0000-0000-0000-000000000003', '00000000-0000-0000-0000-000000000001', 'Bebidas', 'Refrigerantes, sucos e drinks', 3, 'https://images.unsplash.com/photo-1554866585-cd94860890b7?w=200', true),
('a4000000-0000-0000-0000-000000000004', '00000000-0000-0000-0000-000000000001', 'Sobremesas', 'Doces irresistiveis', 4, 'https://images.unsplash.com/photo-1606313564200-e75d5e30476c?w=200', true)
ON CONFLICT (id) DO NOTHING;

-- Insert products (matching schema)
INSERT INTO produtos (id, loja_id, categoria_id, nome, descricao, preco_base, imagem_url, tempo_preparo_estimado, disponivel, ativo, destaque) VALUES
('b1000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001', 'a1000000-0000-0000-0000-000000000001', 'Classic Burger', 'Hamburguer 180g, queijo cheddar, alface e tomate', 32.90, 'https://images.unsplash.com/photo-1568901346375-23c9450c58cd?w=400', 15, true, true, true),
('b1000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000001', 'a1000000-0000-0000-0000-000000000001', 'Bacon Supreme', 'Hamburguer duplo 360g, bacon crocante, queijo e molho especial', 45.90, 'https://images.unsplash.com/photo-1553979459-d2229ba7433b?w=400', 18, true, true, true),
('b1000000-0000-0000-0000-000000000003', '00000000-0000-0000-0000-000000000001', 'a1000000-0000-0000-0000-000000000001', 'Veggie Burger', 'Hamburguer de grao de bico com legumes', 34.90, 'https://images.unsplash.com/photo-1520072959219-c595dc870360?w=400', 15, true, true, false),
('b2000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001', 'a2000000-0000-0000-0000-000000000002', 'Batata Frita', 'Porcao de batata frita crocante', 18.90, 'https://images.unsplash.com/photo-1573080496219-bb080dd4f877?w=400', 10, true, true, false),
('b2000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000001', 'a2000000-0000-0000-0000-000000000002', 'Onion Rings', 'Aneis de cebola empanados', 22.90, 'https://images.unsplash.com/photo-1639024471283-03518833c99f?w=400', 10, true, true, false),
('b2000000-0000-0000-0000-000000000003', '00000000-0000-0000-0000-000000000001', 'a2000000-0000-0000-0000-000000000002', 'Batata com Cheddar', 'Batata com cheddar e bacon', 28.90, 'https://images.unsplash.com/photo-1585109649139-366815a0d713?w=400', 12, true, true, true),
('b3000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001', 'a3000000-0000-0000-0000-000000000003', 'Coca-Cola 350ml', 'Refrigerante gelado', 7.90, 'https://images.unsplash.com/photo-1554866585-cd94860890b7?w=400', 1, true, true, false),
('b3000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000001', 'a3000000-0000-0000-0000-000000000003', 'Suco Natural', 'Suco de laranja 400ml', 12.90, 'https://images.unsplash.com/photo-1621506289937-a8e4df240d0b?w=400', 5, true, true, false),
('b3000000-0000-0000-0000-000000000003', '00000000-0000-0000-0000-000000000001', 'a3000000-0000-0000-0000-000000000003', 'Milkshake', 'Milkshake de chocolate 500ml', 19.90, 'https://images.unsplash.com/photo-1572490122747-3968b75cc699?w=400', 8, true, true, true),
('b4000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001', 'a4000000-0000-0000-0000-000000000004', 'Brownie com Sorvete', 'Brownie quente com sorvete', 24.90, 'https://images.unsplash.com/photo-1606313564200-e75d5e30476c?w=400', 5, true, true, true),
('b4000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000001', 'a4000000-0000-0000-0000-000000000004', 'Petit Gateau', 'Bolo com centro derretido', 28.90, 'https://images.unsplash.com/photo-1624353365286-3f8d62daad51?w=400', 10, true, true, false)
ON CONFLICT (id) DO NOTHING;

-- Insert mesas (matching schema: id, loja_id, numero, status, capacidade, localizacao, qr_code_identificador, ativa)
INSERT INTO mesas (id, loja_id, numero, status, capacidade, localizacao, qr_code_identificador, ativa) VALUES
('c1000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001', 1, 'livre', 4, 'Salao Principal', 'MESA1-ABC123', true),
('c1000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000001', 2, 'livre', 4, 'Salao Principal', 'MESA2-DEF456', true),
('c1000000-0000-0000-0000-000000000003', '00000000-0000-0000-0000-000000000001', 3, 'livre', 6, 'Salao Principal', 'MESA3-GHI789', true),
('c1000000-0000-0000-0000-000000000004', '00000000-0000-0000-0000-000000000001', 4, 'livre', 2, 'Varanda', 'MESA4-JKL012', true),
('c1000000-0000-0000-0000-000000000005', '00000000-0000-0000-0000-000000000001', 5, 'livre', 8, 'Area VIP', 'MESA5-MNO345', true)
ON CONFLICT (id) DO NOTHING;

-- Insert default users for testing
-- Password for all users: admin123 (BCrypt hash with $2a$ prefix, cost 10)
-- Hash generated using: BCrypt.hashpw("admin123", BCrypt.gensalt(10))
INSERT INTO usuarios (id, loja_id, email, nome, perfil, senha_hash, ativo) VALUES
('d1000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001', 'admin@restaurante.com', 'Administrador', 'admin', '$2a$10$iutHvlTzaHBmATik0YGu3.j6Qw9nrffBJU7Hx0AdRnk6kuuIRv14y', true),
('d1000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000001', 'gerente@restaurante.com', 'Gerente Silva', 'gerente', '$2a$10$iutHvlTzaHBmATik0YGu3.j6Qw9nrffBJU7Hx0AdRnk6kuuIRv14y', true),
('d1000000-0000-0000-0000-000000000003', '00000000-0000-0000-0000-000000000001', 'cozinha@restaurante.com', 'Chef Carlos', 'cheff', '$2a$10$iutHvlTzaHBmATik0YGu3.j6Qw9nrffBJU7Hx0AdRnk6kuuIRv14y', true),
('d1000000-0000-0000-0000-000000000004', '00000000-0000-0000-0000-000000000001', 'garcom@restaurante.com', 'Joao Garcom', 'garcom', '$2a$10$iutHvlTzaHBmATik0YGu3.j6Qw9nrffBJU7Hx0AdRnk6kuuIRv14y', true),
('d1000000-0000-0000-0000-000000000005', '00000000-0000-0000-0000-000000000001', 'caixa@restaurante.com', 'Maria Caixa', 'caixa', '$2a$10$iutHvlTzaHBmATik0YGu3.j6Qw9nrffBJU7Hx0AdRnk6kuuIRv14y', true),
('d1000000-0000-0000-0000-000000000006', '00000000-0000-0000-0000-000000000001', 'mesa@restaurante.com', 'Tablet Mesa', 'cliente_mesa', '$2a$10$iutHvlTzaHBmATik0YGu3.j6Qw9nrffBJU7Hx0AdRnk6kuuIRv14y', true),
('d1000000-0000-0000-0000-000000000007', '00000000-0000-0000-0000-000000000001', 'entregador@restaurante.com', 'Entregador Demo', 'entregador', '$2a$10$iutHvlTzaHBmATik0YGu3.j6Qw9nrffBJU7Hx0AdRnk6kuuIRv14y', true)
ON CONFLICT (id) DO NOTHING;

-- Insert default courier linked to demo user
INSERT INTO entregadores (id, loja_id, usuario_id, nome, telefone, email, tipo_veiculo, ativo, disponivel, max_pedidos_simultaneos)
VALUES (
    'e1000000-0000-0000-0000-000000000001',
    '00000000-0000-0000-0000-000000000001',
    'd1000000-0000-0000-0000-000000000007',
    'Entregador Demo',
    '(11) 99999-0001',
    'entregador@restaurante.com',
    'Moto',
    true,
    true,
    3
) ON CONFLICT (id) DO NOTHING;

-- Insert default system configuration
INSERT INTO configuracoes_sistema (loja_id, nome_estabelecimento)
VALUES (
    '00000000-0000-0000-0000-000000000001',
    'Restaurante MesaDigital'
) ON CONFLICT (loja_id) DO NOTHING;
