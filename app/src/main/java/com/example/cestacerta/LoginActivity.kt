package com.example.cestacerta

import android.content.Intent
import android.os.Bundle
import android.util.Patterns
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import androidx.lifecycle.lifecycleScope
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.material.button.MaterialButton
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.exception.AuthErrorCode
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.providers.builtin.IDToken
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class LoginActivity : AppCompatActivity() {
    private lateinit var etEmail: EditText
    private lateinit var etSenha: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_login)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.login)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        etEmail = findViewById(R.id.etEmail)
        etSenha = findViewById(R.id.etSenha)

        val btnLogin = findViewById<MaterialButton>(R.id.btnLogin)
        btnLogin.setOnClickListener {
            if (validarCampos()) entrar(btnLogin)
        }

        findViewById<TextView>(R.id.tvEsqueciSenha).setOnClickListener {
            startActivity(Intent(this, RecuperacaoSenhaActivity::class.java))
        }

        val ivLoginGoogle = findViewById<ImageView>(R.id.ivLoginGoogle)
        ivLoginGoogle.setOnClickListener { entrarComGoogle(ivLoginGoogle) }

        findViewById<TextView>(R.id.tvCadastro).setOnClickListener {
            startActivity(Intent(this, CadastroUsuarioActivity::class.java))
        }

        configurarBarraInferior()
    }

    private fun entrar(botao: MaterialButton) {
        val emailDigitado = etEmail.text.toString().trim()
        val senhaDigitada = etSenha.text.toString()

        botao.isEnabled = false
        lifecycleScope.launch {
            try {
                supabase.auth.signInWith(Email) {
                    email = emailDigitado
                    password = senhaDigitada
                }
                abrirInicio()
            } catch (e: CancellationException) {
                throw e
            } catch (e: AuthRestException) {
                val mensagem = when (e.errorCode) {
                    AuthErrorCode.InvalidCredentials -> getString(R.string.erro_credenciais)
                    AuthErrorCode.EmailNotConfirmed -> getString(R.string.erro_email_nao_confirmado)
                    else -> getString(R.string.erro_entrar)
                }
                Toast.makeText(this@LoginActivity, mensagem, Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this@LoginActivity, getString(R.string.erro_conexao), Toast.LENGTH_SHORT).show()
            } finally {
                botao.isEnabled = true
            }
        }
    }

    // ---------------------------------------------------------------
    // LOGIN COM GOOGLE
    //   1) o Android mostra as contas Google do aparelho (Credential Manager)
    //      e devolve um "ID token" assinado pelo Google;
    //   2) o token vai para o Supabase, que confere e cria/entra na conta.
    //   Na primeira vez, o banco cria o perfil como "cliente" (trigger criar_perfil).
    // ---------------------------------------------------------------
    private fun entrarComGoogle(botao: View) {
        val webClientId = BuildConfig.GOOGLE_WEB_CLIENT_ID
        if (webClientId.isBlank()) {
            Toast.makeText(this, getString(R.string.erro_google_nao_configurado), Toast.LENGTH_SHORT).show()
            return
        }

        // "Nonce": número aleatório de uso único que impede reaproveitar um token roubado.
        // O Google recebe a versão embaralhada (SHA-256); o Supabase recebe a original e confere.
        val nonce = UUID.randomUUID().toString()
        val nonceHash = MessageDigest.getInstance("SHA-256")
            .digest(nonce.toByteArray())
            .joinToString("") { "%02x".format(it) }

        val pedido = GetCredentialRequest.Builder()
            .addCredentialOption(
                GetSignInWithGoogleOption.Builder(webClientId)
                    .setNonce(nonceHash)
                    .build()
            )
            .build()

        botao.isEnabled = false
        lifecycleScope.launch {
            try {
                val resposta = CredentialManager.create(this@LoginActivity)
                    .getCredential(this@LoginActivity, pedido)
                val credencial = resposta.credential
                if (credencial !is CustomCredential ||
                    credencial.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                ) {
                    Toast.makeText(this@LoginActivity, getString(R.string.erro_google), Toast.LENGTH_SHORT).show()
                    return@launch
                }
                val tokenGoogle = GoogleIdTokenCredential.createFrom(credencial.data).idToken

                supabase.auth.signInWith(IDToken) {
                    idToken = tokenGoogle
                    provider = Google
                    this.nonce = nonce
                }
                abrirInicio()
            } catch (e: CancellationException) {
                throw e
            } catch (e: GetCredentialCancellationException) {
                // O usuário fechou a lista de contas: não faz nada
            } catch (e: NoCredentialException) {
                Toast.makeText(this@LoginActivity, getString(R.string.erro_google_sem_conta), Toast.LENGTH_LONG).show()
            } catch (e: GetCredentialException) {
                Toast.makeText(this@LoginActivity, getString(R.string.erro_google), Toast.LENGTH_SHORT).show()
            } catch (e: AuthRestException) {
                Toast.makeText(this@LoginActivity, getString(R.string.erro_google_recusado), Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this@LoginActivity, getString(R.string.erro_conexao), Toast.LENGTH_SHORT).show()
            } finally {
                botao.isEnabled = true
            }
        }
    }

    private fun abrirInicio() {
        val abrir = Intent(this, InicioActivity::class.java)
        abrir.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        startActivity(abrir)
    }

    private fun validarCampos(): Boolean {
        val email = etEmail.text.toString().trim()
        val senha = etSenha.text.toString()

        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            etEmail.error = getString(R.string.erro_email_invalido)
            etEmail.requestFocus()
            return false
        }
        if (senha.isEmpty()) {
            etSenha.error = getString(R.string.erro_informe_senha)
            etSenha.requestFocus()
            return false
        }
        return true
    }
}