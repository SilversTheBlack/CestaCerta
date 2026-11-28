package com.example.cestacerta

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable
private data class Perfil(val nome: String, val tipo: String)

private const val BUCKET_AVATARES = "avatares"
private const val TAMANHO_FOTO = 512

private fun caminhoFoto(usuarioId: String) = "$usuarioId/avatar.jpg"

class PerfilActivity : AppCompatActivity() {
    private lateinit var ivFotoPerfil: ImageView
    private lateinit var tvNome: TextView
    private lateinit var tvEmail: TextView
    private lateinit var tvTipoPerfil: TextView
    private lateinit var btnCadastrarMercado: MaterialButton
    private lateinit var tvTituloMeusMercados: TextView
    private lateinit var listaMeusMercados: LinearLayout
    private var ehVendedor = false
    private var dadosCarregados = false

    private val escolherFoto =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) enviarFoto(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_perfil)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.perfil)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        ivFotoPerfil = findViewById(R.id.ivFotoPerfil)
        ivFotoPerfil.clipToOutline = true

        tvNome = findViewById(R.id.tvNome)
        tvEmail = findViewById(R.id.tvEmail)
        tvTipoPerfil = findViewById(R.id.tvTipoPerfil)

        ivFotoPerfil.setOnClickListener {
            escolherFoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }

        findViewById<TextView>(R.id.tvRedefinirSenha).setOnClickListener {
            val abrir = Intent(this, RecuperacaoSenhaActivity::class.java)
            abrir.putExtra(RecuperacaoSenhaActivity.EXTRA_EMAIL, tvEmail.text.toString())
            startActivity(abrir)
        }

        tvTituloMeusMercados = findViewById(R.id.tvTituloMeusMercados)
        listaMeusMercados = findViewById(R.id.listaMeusMercados)

        btnCadastrarMercado = findViewById(R.id.btnCadastrarMercado)
        btnCadastrarMercado.setOnClickListener {
            startActivity(Intent(this, CadastroMercadoActivity::class.java))
        }

        val btnSair = findViewById<MaterialButton>(R.id.btnSair)
        btnSair.setOnClickListener { sair(btnSair) }

        configurarBarraInferior()
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            supabase.auth.awaitInitialization()
            val usuario = supabase.auth.currentUserOrNull()
            if (usuario == null) {
                startActivity(Intent(this@PerfilActivity, LoginActivity::class.java))
                finish()
                return@launch
            }
            if (!dadosCarregados) {
                dadosCarregados = true
                launch { carregarFoto(usuario.id) }
                carregarPerfil(usuario)
            }
            // Recarrega sempre: o vendedor pode ter acabado de cadastrar um mercado
            if (ehVendedor) carregarMeusMercados(usuario.id)
        }
    }

    private suspend fun carregarPerfil(usuario: UserInfo) {
        tvEmail.text = usuario.email
        try {
            val perfil = supabase.from("perfis")
                .select(Columns.list("nome", "tipo")) {
                    filter { eq("id", usuario.id) }
                }
                .decodeSingle<Perfil>()
            tvNome.text = perfil.nome
            ehVendedor = perfil.tipo == "vendedor"
            tvTipoPerfil.text = if (ehVendedor) getString(R.string.perfil_vendedor) else getString(R.string.perfil_cliente)
            // Só vendedor pode cadastrar mercado (o banco também bloqueia cliente)
            btnCadastrarMercado.visibility = if (ehVendedor) View.VISIBLE else View.GONE
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.erro_carregar_perfil), Toast.LENGTH_SHORT).show()
        }
    }

    // Mercados cadastrados por este vendedor; tocar em um abre a tela do mercado.
    // SQL: select id, nome, endereco from empresas where vendedor_id = ? order by nome
    private suspend fun carregarMeusMercados(usuarioId: String) {
        try {
            val mercados = supabase.from("empresas")
                .select(Columns.list("id", "nome", "endereco")) {
                    filter { eq("vendedor_id", usuarioId) }
                    order("nome", Order.ASCENDING)
                }
                .decodeList<Mercado>()

            listaMeusMercados.removeAllViews()
            for (mercado in mercados) {
                val card = layoutInflater.inflate(R.layout.item_mercado_inicio, listaMeusMercados, false)
                card.findViewById<TextView>(R.id.tvNomeMercado).text = mercado.nome
                card.findViewById<TextView>(R.id.tvEnderecoMercado).text = mercado.endereco
                card.setOnClickListener {
                    val abrir = Intent(this, MercadoEspecificoActivity::class.java)
                    abrir.putExtra(MercadoEspecificoActivity.EXTRA_ID, mercado.id)
                    abrir.putExtra(MercadoEspecificoActivity.EXTRA_NOME, mercado.nome)
                    abrir.putExtra(MercadoEspecificoActivity.EXTRA_ENDERECO, mercado.endereco)
                    startActivity(abrir)
                }
                listaMeusMercados.addView(card)
            }
            val visivel = if (mercados.isEmpty()) View.GONE else View.VISIBLE
            tvTituloMeusMercados.visibility = visivel
            listaMeusMercados.visibility = visivel
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Sem conexão: deixa a lista como estava
        }
    }

    private suspend fun carregarFoto(usuarioId: String) {
        try {
            val bytes = supabase.storage.from(BUCKET_AVATARES).downloadAuthenticated(caminhoFoto(usuarioId))
            val bitmap = withContext(Dispatchers.Default) {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
            if (bitmap != null) mostrarFoto(bitmap)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Usuário ainda não tem foto (ou sem conexão): mantém o ícone padrão
        }
    }

    private fun enviarFoto(uri: Uri) {
        val usuario = supabase.auth.currentUserOrNull() ?: return
        ivFotoPerfil.isEnabled = false
        lifecycleScope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { prepararFoto(uri, TAMANHO_FOTO) }
                supabase.storage.from(BUCKET_AVATARES).upload(caminhoFoto(usuario.id), bytes) {
                    upsert = true
                    contentType = ContentType.Image.JPEG
                }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { mostrarFoto(it) }
                Toast.makeText(this@PerfilActivity, getString(R.string.foto_atualizada), Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(this@PerfilActivity, getString(R.string.erro_salvar_foto), Toast.LENGTH_SHORT).show()
            } finally {
                ivFotoPerfil.isEnabled = true
            }
        }
    }

    private fun mostrarFoto(bitmap: Bitmap) {
        ivFotoPerfil.setPadding(0, 0, 0, 0)
        ivFotoPerfil.scaleType = ImageView.ScaleType.CENTER_CROP
        ivFotoPerfil.setImageBitmap(bitmap)
    }

    private fun sair(botao: MaterialButton) {
        botao.isEnabled = false
        lifecycleScope.launch {
            try {
                supabase.auth.signOut()
                val abrir = Intent(this@PerfilActivity, InicioActivity::class.java)
                abrir.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                startActivity(abrir)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(this@PerfilActivity, getString(R.string.erro_sair), Toast.LENGTH_SHORT).show()
            } finally {
                botao.isEnabled = true
            }
        }
    }
}