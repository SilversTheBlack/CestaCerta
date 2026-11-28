package com.example.cestacerta

// Ícone de cada categoria (pelo nome que está no banco).
// Categoria sem ícone próprio usa o ícone genérico de produto.
private val ICONES_CATEGORIA = mapOf(
    "Bebidas" to R.drawable.cat_bebidas,
    "Carnes" to R.drawable.cat_carnes,
    "Higiene" to R.drawable.cat_higiene,
    "Hortifruti" to R.drawable.cat_hortifruti,
    "Laticínios" to R.drawable.cat_frios,
    "Limpeza" to R.drawable.cat_limpeza,
    "Mercearia" to R.drawable.cat_mercearia,
    "Padaria" to R.drawable.cat_padaria
)

fun iconeDaCategoria(nome: String): Int = ICONES_CATEGORIA[nome] ?: R.drawable.ic_produto
