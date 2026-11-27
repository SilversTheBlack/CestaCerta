package com.example.cestacerta

import android.content.Intent
import android.os.Bundle
import android.util.Patterns
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.exception.AuthErrorCode
import io.github.jan.supabase.auth.exception.AuthRestException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

// Recuperação de senha em 2 passos:
//   1) o usuário informa o e-mail e o Supabase manda um código;
//   2) o usuário digita o código + a nova senha. O código faz o login
//      e, já logado, a senha é trocada.
class RecuperacaoSenhaActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_EMAIL = "email"
    }

    private lateinit var etEmail: EditText
    private lateinit var etCodigo: EditText
    private lateinit var etNovaSenha: EditText
    private lateinit var etConfirmarSenha: EditText
    private lateinit var grupoNovaSenha: LinearLayout

    // E-mail para o qual o código foi enviado (o campo pode ser editado depois)
    private var emailEnviado: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_recuperacao_senha)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.recuperacao_senha)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        etEmail = findViewById(R.id.etEmailRecuperacao)
        etCodigo = findViewById(R.id.etCodigo)
        etNovaSenha = findViewById(R.id.etNovaSenha)
        etConfirmarSenha = findViewById(R.id.etConfirmarSenha)
        grupoNovaSenha = findViewById(R.id.grupoNovaSenha)

        // Vindo do Perfil, o e-mail já chega preenchido
        intent.getStringExtra(EXTRA_EMAIL)?.let { etEmail.setText(it) }

        val btnEnviarCodigo = findViewById<MaterialButton>(R.id.btnEnviarCodigo)
        btnEnviarCodigo.setOnClickListener { enviarCodigo(btnEnviarCodigo) }

        val btnSalvarSenha = findViewById<MaterialButton>(R.id.btnSalvarSenha)
        btnSalvarSenha.setOnClickListener { salvarSenha(btnSalvarSenha) }

        findViewById<MaterialButton>(R.id.btnVoltarInicio).setOnClickListener {
            finish()
        }
    }

    // PASSO 1: pede ao Supabase para mandar o código de recuperação por e-mail
    private fun enviarCodigo(botao: MaterialButton) {
        val email = etEmail.text.toString().trim()
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            etEmail.error = "E-mail inválido"
            etEmail.requestFocus()
            return
        }

        botao.isEnabled = false
        lifecycleScope.launch {
            try {
                supabase.auth.resetPasswordForEmail(email)
                emailEnviado = email
                grupoNovaSenha.visibility = View.VISIBLE
                botao.setText(R.string.reenviar_codigo)
                etCodigo.requestFocus()
                mostrar("Se existir uma conta com $email, o código foi enviado. Confira também o spam.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: AuthRestException) {
                mostrar(
                    if (e.errorCode == AuthErrorCode.OverEmailSendRateLimit)
                        "Muitos pedidos seguidos. Espere alguns minutos e tente de novo."
                    else
                        "Não foi possível enviar o código. Tente novamente."
                )
            } catch (e: Exception) {
                mostrar("Erro de conexão. Tente novamente.")
            } finally {
                botao.isEnabled = true
            }
        }
    }

    // PASSO 2: confere o código (isso faz o login) e troca a senha
    private fun salvarSenha(botao: MaterialButton) {
        val email = emailEnviado ?: return
        if (!validarNovaSenha()) return
        val codigo = etCodigo.text.toString().trim()
        val novaSenha = etNovaSenha.text.toString()

        botao.isEnabled = false
        lifecycleScope.launch {
            try {
                supabase.auth.verifyEmailOtp(type = OtpType.Email.RECOVERY, email = email, token = codigo)
            } catch (e: CancellationException) {
                throw e
            } catch (e: AuthRestException) {
                etCodigo.error = "Código inválido ou expirado"
                etCodigo.requestFocus()
                botao.isEnabled = true
                return@launch
            } catch (e: Exception) {
                mostrar("Erro de conexão. Tente novamente.")
                botao.isEnabled = true
                return@launch
            }

            try {
                supabase.auth.updateUser { password = novaSenha }
                mostrar("Senha alterada! Você já está conectado.")
                // O usuário fica logado: volta para o Início limpando as telas anteriores
                val abrir = Intent(this@RecuperacaoSenhaActivity, InicioActivity::class.java)
                abrir.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                startActivity(abrir)
            } catch (e: CancellationException) {
                throw e
            } catch (e: AuthRestException) {
                if (e.errorCode == AuthErrorCode.SamePassword) {
                    etNovaSenha.error = "A nova senha precisa ser diferente da atual"
                    etNovaSenha.requestFocus()
                } else {
                    mostrar("Não foi possível alterar a senha. Tente novamente.")
                }
            } catch (e: Exception) {
                mostrar("Erro de conexão. Tente novamente.")
            } finally {
                botao.isEnabled = true
            }
        }
    }

    private fun validarNovaSenha(): Boolean {
        if (etCodigo.text.toString().isBlank()) {
            etCodigo.error = "Informe o código recebido"
            etCodigo.requestFocus()
            return false
        }
        val senha = etNovaSenha.text.toString()
        if (!senhaForte(senha)) {
            etNovaSenha.error = "A senha não atende aos requisitos"
            etNovaSenha.requestFocus()
            return false
        }
        if (etConfirmarSenha.text.toString() != senha) {
            etConfirmarSenha.error = "As senhas não são iguais"
            etConfirmarSenha.requestFocus()
            return false
        }
        return true
    }

    private fun mostrar(mensagem: String) {
        Toast.makeText(this, mensagem, Toast.LENGTH_LONG).show()
    }
}
