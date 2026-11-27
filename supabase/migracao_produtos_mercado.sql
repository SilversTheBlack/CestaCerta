-- =====================================================================
-- CestaCerta — view da tela de Produtos do Mercado
-- Rodar UMA vez no SQL Editor do Supabase (depois do schema.sql).
-- Pode ser rodado de novo sem erro ("create or replace").
-- =====================================================================

-- Tela "produtos do mercado": produtos que um mercado vende, com o preço de hoje.
-- Usa precos_atuais, então o preço já considera promoção ativa.
create or replace view produtos_mercado with (security_invoker = true) as
select
  pa.empresa_id,
  p.categoria_id,
  p.id          as produto_id,
  p.nome,
  p.marca,
  p.medida,
  p.imagem_url,
  pa.preco_final,
  pa.em_promocao,
  pa.atualizado_em
from precos_atuais pa
join produtos p on p.id = pa.produto_id;
-- uso: select * from produtos_mercado
--      where empresa_id = ? and categoria_id = ? and nome ilike '%busca%' order by nome;

-- Avisa a API do Supabase (PostgREST) que existe uma view nova, para o app enxergar na hora
notify pgrst, 'reload schema';