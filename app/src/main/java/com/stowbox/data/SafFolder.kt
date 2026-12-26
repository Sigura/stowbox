// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** A child of the backup folder. */
data class SafEntry(val name: String, val size: Long, val uri: Uri)

/**
 * The flat backup folder, picked with ACTION_OPEN_DOCUMENT_TREE. Blocking calls: use off the
 * main thread. Errors come out as [IOException] with the provider's own message.
 */
class SafFolder(context: Context, val tree: Uri) {
    private val resolver: ContentResolver = context.applicationContext.contentResolver
    private val rootId = DocumentsContract.getTreeDocumentId(tree)
    val rootUri: Uri = DocumentsContract.buildDocumentUriUsingTree(tree, rootId)

    /** Every file in the folder with its size, in one query. */
    fun list(): Map<String, SafEntry> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, rootId)
        val cols = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_SIZE, Document.COLUMN_MIME_TYPE)
        val out = HashMap<String, SafEntry>()
        val cursor = try {
            resolver.query(children, cols, null, null, null)
        } catch (e: SecurityException) {
            throw IOException("No access to the backup folder any more; pick it again (${e.message})", e)
        } ?: throw IOException("The backup folder can't be listed")
        cursor.use { c ->
            while (c.moveToNext()) {
                if (c.getString(3) == Document.MIME_TYPE_DIR) continue
                val name = c.getString(1) ?: continue
                val size = if (c.isNull(2)) -1L else c.getLong(2)
                out[name] = SafEntry(name, size, DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)))
            }
        }
        return out
    }

    fun displayName(): String = try {
        resolver.query(rootUri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: tree.lastPathSegment.orEmpty()
    } catch (e: SecurityException) {
        tree.lastPathSegment.orEmpty()
    }

    fun create(name: String): Uri = wrap("create $name") {
        DocumentsContract.createDocument(resolver, rootUri, MIME, name)
    } ?: throw IOException("The folder refused to create $name")

    /** [append] opens with mode "wa", which not every provider supports. */
    fun openWrite(uri: Uri, append: Boolean = false): OutputStream =
        wrap("write") { resolver.openOutputStream(uri, if (append) "wa" else "wt") } ?: throw IOException("Can't open $uri for writing")

    fun openRead(uri: Uri): InputStream =
        wrap("read") { resolver.openInputStream(uri) } ?: throw IOException("Can't open $uri for reading")

    /** Renames [uri] to [name] and checks the provider kept the name exactly. */
    fun rename(uri: Uri, name: String): Uri {
        val renamed = wrap("rename to $name") { DocumentsContract.renameDocument(resolver, uri, name) } ?: uri
        val actual = resolver.query(renamed, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
        if (actual != name) throw IOException("The folder named the file \"$actual\" instead of \"$name\"")
        return renamed
    }

    fun delete(uri: Uri): Boolean = try {
        DocumentsContract.deleteDocument(resolver, uri)
    } catch (e: FileNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    } catch (e: IllegalArgumentException) {
        false
    }

    private inline fun <T> wrap(what: String, block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw e
    } catch (e: SecurityException) {
        throw IOException("$what: ${e.message}", e)
    } catch (e: IllegalArgumentException) {
        throw IOException("$what: ${e.message}", e)
    } catch (e: IllegalStateException) {
        throw IOException("$what: ${e.message}", e)
    }

    private companion object {
        // No extension mapping, so providers keep the file name as given.
        const val MIME = "application/octet-stream"
    }
}
