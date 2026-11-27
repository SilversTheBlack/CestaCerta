package com.example.cestacerta

// Ícone de cada categoria (pelo nome que está no banco).
// Categoria sem ícone próprio usa o ícone genérico de produto.
private val ICONES_CATEGORIA = mapOf(
    "Higiene" to R.drawable.cat_higiene,
    "Limpeza" to R.drawable.cat_limpeza,
    "Hortifruti" to R.drawable.cat_hortifruti,
    "Laticínios" to R.drawable.cat_frios,
    "Mercearia" to R.drawable.cat_temperos
)

fun iconeDaCategoria(nome: String): Int = ICONES_CATEGORIA[nome] ?: R.drawable.ic_produto
