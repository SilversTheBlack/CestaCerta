-- =====================================================================
-- CestaCerta — view da tela de Mercado Específico
-- Rodar UMA vez no SQL Editor do Supabase (depois do schema.sql).
-- Pode ser rodado de novo sem erro ("create or replace").
-- =====================================================================

-- Tela "mercado específico": média de preço de cada categoria em um mercado.
-- Usa precos_atuais, então promoções ativas já entram na média.
create or replace view resumo_mercado with (security_invoker = true) as
select
  pa.empresa_id,
  c.id                          as categoria_id,
  c.nome                        as categoria_nome,
  round(avg(pa.preco_final), 2) as media_preco,
  count(*)                      as qtd_produtos
from precos_atuais pa
join produtos p   on p.id = pa.produto_id
join categorias c on c.id = p.categoria_id
group by pa.empresa_id, c.id, c.nome;
-- uso: select * from resumo_mercado where empresa_id = ? order by categoria_nome;
