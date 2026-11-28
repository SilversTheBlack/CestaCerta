package com.example.cestacerta

import java.text.Normalizer
import java.util.Locale

// Tira acentos e deixa em minúsculas: "Café Pilão" -> "cafe pilao".
// Faz o mesmo que a função sem_acento() do banco, para comparar com as colunas nome_busca.
fun semAcento(texto: String): String =
    Normalizer.normalize(texto, Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")   // \p{Mn} = acentos separados da letra pelo NFD
        .lowercase(Locale.ROOT)
