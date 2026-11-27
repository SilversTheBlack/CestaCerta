-- =====================================================================
-- CestaCerta — view da tela de Notificações
-- Rodar UMA vez no SQL Editor do Supabase (depois do schema.sql).
-- Pode ser rodado de novo sem erro ("create or replace").
-- =====================================================================

-- Tela "notificações": promoções que estão valendo hoje, com o desconto em %.
-- Promoção ativa = tem preco_promocional e promocao_ate é nulo ou ainda não passou
-- (a mesma regra da view precos_atuais).
create or replace view promocoes_ativas with (security_invoker = true) as
select
  e.id                as empresa_id,
  e.nome              as empresa_nome,
  p.id                as produto_id,
  p.nome              as produto_nome,
  pr.preco,
  pr.preco_promocional,
  round((1 - pr.preco_promocional / pr.preco) * 100)::int as desconto,
  pr.promocao_ate,
  pr.atualizado_em
from precos pr
join empresas e on e.id = pr.empresa_id
join produtos p on p.id = pr.produto_id
where pr.preco_promocional is not null
  and pr.preco_promocional < pr.preco
  and (pr.promocao_ate is null or pr.promocao_ate >= current_date);
-- uso: select * from promocoes_ativas order by atualizado_em desc limit 30;
