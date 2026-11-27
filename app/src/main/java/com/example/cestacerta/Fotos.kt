package com.example.cestacerta

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.widget.ImageView
import coil3.load
import coil3.request.error
import coil3.request.placeholder
import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID

private const val BUCKET_PRODUTOS = "produtos"

// Mostra a foto do produto (URL do banco) ou o ícone genérico se não tiver/der erro
fun ImageView.mostrarFotoProduto(url: String?) {
    if (url.isNullOrBlank()) {
        setImageResource(R.drawable.ic_produto)
        return
    }
    load(url) {
        placeholder(R.drawable.ic_produto)
        error(R.drawable.ic_produto)
    }
}

// Envia a foto para o bucket público "produtos" e devolve a URL pública dela.
// Caminho: <id do usuário>/<aleatório>.jpg (nome novo a cada envio, nada é sobrescrito)
suspend fun enviarFotoProduto(usuarioId: String, bytes: ByteArray): String {
    val caminho = "$usuarioId/${UUID.randomUUID()}.jpg"
    val bucket = supabase.storage.from(BUCKET_PRODUTOS)
    bucket.upload(caminho, bytes) { contentType = ContentType.Image.JPEG }
    return bucket.publicUrl(caminho)
}

// Reduz a imagem (lado menor = tamanho), corrige a rotação da câmera e comprime em JPEG.
// Rodar fora da thread principal (Dispatchers.IO).
fun Context.prepararFoto(uri: Uri, tamanho: Int): ByteArray {
    val limites = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, limites) }

    var amostra = 1
    while (limites.outWidth / (amostra * 2) >= tamanho &&
        limites.outHeight / (amostra * 2) >= tamanho
    ) amostra *= 2

    val original = contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = amostra })
    } ?: throw IOException("Imagem inválida")

    val orientacao = contentResolver.openInputStream(uri)?.use {
        ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    } ?: ExifInterface.ORIENTATION_NORMAL
    val rotacao = when (orientacao) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }

    val escala = tamanho.toFloat() / minOf(original.width, original.height)
    val matriz = Matrix().apply {
        if (escala < 1f) postScale(escala, escala)
        postRotate(rotacao)
    }
    val final = Bitmap.createBitmap(original, 0, 0, original.width, original.height, matriz, true)

    return ByteArrayOutputStream().use { saida ->
        final.compress(Bitmap.CompressFormat.JPEG, 85, saida)
        saida.toByteArray()
    }
}
