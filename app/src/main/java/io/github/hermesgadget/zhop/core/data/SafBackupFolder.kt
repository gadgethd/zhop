package io.github.hermesgadget.zhop.core.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.net.toUri
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import java.io.FileNotFoundException
import java.io.IOException

private val Context.ownedBackupDocuments by preferencesDataStore("zhop_owned_backup_documents")

internal class SafBackupFolder(context: Context) : BackupFolder {
    private val resolver = context.contentResolver
    private val ledger = context.ownedBackupDocuments

    override fun remember(tree: String): Boolean {
        val uri = localTree(tree) ?: return false
        return try {
            resolver.takePersistableUriPermission(uri, READ_WRITE)
            hasAccess(tree)
        } catch (_: SecurityException) {
            false
        }
    }

    override fun release(tree: String) {
        val uri = localTree(tree) ?: return
        try {
            resolver.releasePersistableUriPermission(uri, READ_WRITE)
        } catch (_: SecurityException) {
            // The user or the provider already revoked access.
        }
    }

    override fun hasAccess(tree: String): Boolean {
        val uri = localTree(tree) ?: return false
        return resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission && it.isWritePermission }
    }

    override suspend fun write(tree: String, name: String, data: String) {
        val uri = localTree(tree) ?: throw IOException()
        val parent = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
        val document = DocumentsContract.createDocument(resolver, parent, "application/json", name)
            ?: throw IOException()
        try {
            val stream = resolver.openOutputStream(document, "wt") ?: throw IOException()
            stream.bufferedWriter(Charsets.UTF_8).use { it.write(data) }
        } catch (e: Exception) {
            try {
                DocumentsContract.deleteDocument(resolver, document)
            } catch (_: Exception) {
                // Best effort: never add a partial write to the retention ledger.
            }
            throw e
        }
        // Do not infer ownership from names. Only remember exact document URIs returned by the provider.
        ledger.edit { prefs ->
            val key = ledgerKey(tree)
            prefs[key] = Json.encodeToString(decode(prefs[key]) + document.toString())
        }
    }

    override suspend fun ownedDocuments(tree: String): List<String> = decode(ledger.data.first()[ledgerKey(tree)])

    override suspend fun remove(tree: String, document: String) {
        val uri = document.toUri()
        try {
            val exists = resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)
                ?.use { it.moveToFirst() } ?: throw IOException()
            if (exists && !DocumentsContract.deleteDocument(resolver, uri)) throw IOException()
        } catch (_: FileNotFoundException) {
            // The user already removed this backup.
        }
        ledger.edit { prefs ->
            val key = ledgerKey(tree)
            prefs[key] = Json.encodeToString(decode(prefs[key]) - document)
        }
    }

    private fun ledgerKey(tree: String) = stringPreferencesKey("owned:$tree")
    private fun decode(value: String?): List<String> = value?.let { Json.decodeFromString(it) } ?: emptyList()

    private fun localTree(raw: String): Uri? = raw.toUri().takeIf {
        // Do not rely on the picker hint alone: only Android's local storage volumes may receive backups.
        it.scheme == "content" && it.authority == "com.android.externalstorage.documents" &&
            DocumentsContract.isTreeUri(it) && it.pathSegments.size == 2
    }

    private companion object {
        const val READ_WRITE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}
