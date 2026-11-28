package com.example.cestacerta

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.widget.ImageButton
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import androidx.lifecycle.lifecycleScope
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.launch

fun AppCompatActivity.configurarBarraInferior() {
    findViewById<ImageButton>(R.id.btnInicio).setOnClickListener { abrirTela(InicioActivity::class.java) }
    findViewById<ImageButton>(R.id.btnNotificacoes).setOnClickListener { abrirTela(NotificacoesActivity::class.java) }
    findViewById<ImageButton>(R.id.btnSobre).setOnClickListener { abrirTela(SobreNosActivity::class.java) }
    findViewById<ImageButton>(R.id.btnPerfil).setOnClickListener {
        lifecycleScope.launch {
            supabase.auth.awaitInitialization()
            if (estaLogado()) abrirTela(PerfilActivity::class.java) else abrirTela(LoginActivity::class.java)
        }
    }
    destacarAbaAtual()
}

// Pinta de laranja só o ícone da seção em que a tela está; os outros ficam com a cor original.
// As telas de navegação (categoria, mercado, produto, busca) contam como "Início".
private fun AppCompatActivity.destacarAbaAtual() {
    val abaAtual = when (this) {
        is NotificacoesActivity -> R.id.btnNotificacoes
        is SobreNosActivity -> R.id.btnSobre
        is PerfilActivity, is LoginActivity -> R.id.btnPerfil
        else -> R.id.btnInicio
    }
    val laranja = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.laranja_destaque))
    for (id in listOf(R.id.btnInicio, R.id.btnNotificacoes, R.id.btnSobre, R.id.btnPerfil)) {
        val botao = findViewById<ImageButton>(id)
        val cor = if (id == abaAtual) laranja else null   // null = sem tinta (cor do próprio ícone)
        // Os layouts usam android:tint e app:tint; os dois precisam ser trocados
        botao.imageTintList = cor
        ImageViewCompat.setImageTintList(botao, cor)
    }
}

fun estaLogado(): Boolean = supabase.auth.currentSessionOrNull() != null

fun AppCompatActivity.exigirLogin(acao: () -> Unit) {
    lifecycleScope.launch {
        supabase.auth.awaitInitialization()
        if (estaLogado()) {
            acao()
        } else {
            Toast.makeText(this@exigirLogin, "Entre na sua conta para fazer isso", Toast.LENGTH_SHORT).show()
            abrirTela(LoginActivity::class.java)
        }
    }
}

private fun AppCompatActivity.abrirTela(destino: Class<out Activity>) {
    if (this::class.java == destino) return
    val intent = Intent(this, destino).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
    startActivity(intent)
}
