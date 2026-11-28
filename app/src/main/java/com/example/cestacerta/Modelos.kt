package com.example.cestacerta

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class NovaEmpresa(
    @SerialName("vendedor_id") val vendedorId: String,
    val nome: String,
    val cnpj: String?,
    val endereco: String,
    val latitude: Double,
    val longitude: Double
)

// Classes de leitura usadas pela tela de Início.
// Cada uma representa uma linha de uma tabela do Supabase: os nomes das
// propriedades são iguais aos das colunas, porque o Supabase devolve JSON
// e o @Serializable converte JSON -> objeto Kotlin.

@Serializable
data class Categoria(
    val id: Long,
    val nome: String,
    val icone: String? = null
)

@Serializable
data class Mercado(
    val id: Long,
    val nome: String,
    val endereco: String
)

// Mercado com o dono (tela de Mercado Específico: o dono vê todas as categorias).
@Serializable
data class MercadoComDono(
    val id: Long,
    val nome: String,
    val endereco: String,
    val latitude: Double,
    val longitude: Double,
    @SerialName("vendedor_id") val vendedorId: String
)

// Média de preço de uma categoria em um mercado (view "resumo_mercado", tela de Categoria).
@Serializable
data class MediaCategoriaMercado(
    @SerialName("empresa_id") val empresaId: Long,
    @SerialName("media_preco") val mediaPreco: Double
)

// Uma linha da view "resumo_mercado" (tela de Mercado Específico).
@Serializable
data class ResumoMercado(
    @SerialName("categoria_id") val categoriaId: Long,
    @SerialName("categoria_nome") val categoriaNome: String,
    @SerialName("media_preco") val mediaPreco: Double,
    @SerialName("qtd_produtos") val qtdProdutos: Long
)

// Uma linha da view "produtos_mercado" (tela de Produtos do Mercado).
@Serializable
data class ProdutoMercado(
    @SerialName("produto_id") val produtoId: Long,
    val nome: String,
    val medida: String? = null,
    @SerialName("imagem_url") val imagemUrl: String? = null,
    @SerialName("preco_final") val precoFinal: Double,
    @SerialName("em_promocao") val emPromocao: Boolean,
    @SerialName("atualizado_em") val atualizadoEm: String
)

// Produto da tabela "produtos" (busca, Produto Específico e sugestões do cadastro).
@Serializable
data class ProdutoBuscado(
    val id: Long,
    val nome: String,
    val medida: String? = null,
    @SerialName("imagem_url") val imagemUrl: String? = null
)

// Uma linha da view "ranking_produto" (tela de Produto Específico).
@Serializable
data class RankingProduto(
    @SerialName("empresa_id") val empresaId: Long,
    @SerialName("empresa_nome") val empresaNome: String,
    val endereco: String,
    @SerialName("preco_final") val precoFinal: Double,
    @SerialName("em_promocao") val emPromocao: Boolean
)

// Só o dono do mercado (usado para saber quem pode cadastrar produtos nele).
@Serializable
data class DonoEmpresa(
    @SerialName("vendedor_id") val vendedorId: String
)

// Uma linha da view "promocoes_ativas" (tela de Notificações).
@Serializable
data class PromocaoAtiva(
    @SerialName("empresa_nome") val empresaNome: String,
    @SerialName("produto_id") val produtoId: Long,
    @SerialName("produto_nome") val produtoNome: String,
    val desconto: Int,
    val preco: Double,
    @SerialName("preco_promocional") val precoPromocional: Double,
    @SerialName("promocao_ate") val promocaoAte: String? = null,
    @SerialName("imagem_url") val imagemUrl: String? = null
)

// Classes de escrita do pop-up de cadastro de produto.
@Serializable
data class NovoProduto(
    @SerialName("categoria_id") val categoriaId: Long,
    val nome: String,
    @SerialName("imagem_url") val imagemUrl: String? = null
)

@Serializable
data class ProdutoCriado(
    val id: Long
)

// promocao_ate no formato "aaaa-mm-dd"; null = promoção sem prazo
@Serializable
data class NovoPreco(
    @SerialName("produto_id") val produtoId: Long,
    @SerialName("empresa_id") val empresaId: Long,
    val preco: Double,
    @SerialName("preco_promocional") val precoPromocional: Double?,
    @SerialName("promocao_ate") val promocaoAte: String?
)

// Preço de um produto em um mercado, como está na tabela "precos" (pop-up de edição).
@Serializable
data class PrecoCadastrado(
    val preco: Double,
    @SerialName("preco_promocional") val precoPromocional: Double? = null,
    @SerialName("promocao_ate") val promocaoAte: String? = null
)

// Campos que o vendedor altera no preço (null apaga a promoção).
@Serializable
data class AtualizarPreco(
    val preco: Double,
    @SerialName("preco_promocional") val precoPromocional: Double?,
    @SerialName("promocao_ate") val promocaoAte: String?
)

@Serializable
data class AtualizarFoto(
    @SerialName("imagem_url") val imagemUrl: String
)