package com.nboard.ime

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import java.util.Locale
import kotlinx.coroutines.tasks.await

/** ML Kit English is built in; never construct an English TranslateRemoteModel. */
private fun translationModel(tag: String): TranslateRemoteModel {
    require(tag != TranslateLanguage.ENGLISH && tag in TranslateLanguage.getAllLanguages())
    return TranslateRemoteModel.Builder(tag).build()
}

internal suspend fun listLocalTranslationModels(): Pair<List<TranslationLanguage>, Set<String>> {
    val languages = TranslateLanguage.getAllLanguages().map { tag ->
        TranslationLanguage(tag, Locale.forLanguageTag(tag).getDisplayLanguage(Locale.getDefault()).ifBlank { tag })
    }.sortedWith(compareBy<TranslationLanguage> { it.name }.thenBy { it.tag })
    val installed = RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel::class.java)
        .await().mapTo(mutableSetOf(TranslateLanguage.ENGLISH)) { it.language }
    return languages to installed
}

internal suspend fun downloadLocalTranslationModels(tags: Set<String>): Set<String> {
    val manager = RemoteModelManager.getInstance()
    val conditions = DownloadConditions.Builder().requireWifi().build()
    for (tag in tags) {
        if (tag != TranslateLanguage.ENGLISH) manager.download(translationModel(tag), conditions).await()
    }
    return listLocalTranslationModels().second
}

internal suspend fun deleteLocalTranslationModel(tag: String): Set<String> {
    RemoteModelManager.getInstance().deleteDownloadedModel(translationModel(tag)).await()
    return listLocalTranslationModels().second
}

internal suspend fun translateLocally(source: String, target: String, text: String): String {
    val supported = TranslateLanguage.getAllLanguages()
    require(source in supported && target in supported && source != target)
    val manager = RemoteModelManager.getInstance()
    for (tag in setOf(source, target)) {
        if (tag != TranslateLanguage.ENGLISH && !manager.isModelDownloaded(translationModel(tag)).await()) {
            throw IllegalStateException("Translation model not downloaded")
        }
    }
    val translator = Translation.getClient(TranslatorOptions.Builder()
        .setSourceLanguage(source).setTargetLanguage(target).build())
    try {
        return translator.translate(text).await()
    } finally {
        translator.close()
    }
}
