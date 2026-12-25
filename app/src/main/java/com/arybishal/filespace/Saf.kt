package com.arybishal.filespace

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract

/**
 * Minimal SAF document access via DocumentsContract directly
 * (no DocumentFile dependency). Works for tree URIs from
 * ACTION_OPEN_DOCUMENT_TREE and child document URIs built from them.
 */
object Saf {
    data class Node(
        val uri: Uri,
        val name: String,
        val isFolder: Boolean,
        val size: Long?,
        val modifiedAt: Long?,
        val mimeType: String?,
        val canWrite: Boolean,
        val supportsRename: Boolean = false,
    )

    private val COLUMNS = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_SIZE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        DocumentsContract.Document.COLUMN_FLAGS,
    )

    fun exists(context: Context, uri: Uri): Boolean = node(context, uri) != null

    fun node(context: Context, uri: Uri): Node? {
        return try {
            val docUri = toDocumentUri(uri)
            context.contentResolver.query(docUri, COLUMNS, null, null, null)?.use { c ->
                if (!c.moveToFirst()) return null
                val mime = c.getString(2)
                val flags = if (c.isNull(5)) 0 else c.getInt(5)
                Node(
                    uri = docUri,
                    name = c.getString(1) ?: "(unnamed)",
                    isFolder = mime == DocumentsContract.Document.MIME_TYPE_DIR,
                    size = if (c.isNull(3)) null else c.getLong(3),
                    modifiedAt = if (c.isNull(4)) null else c.getLong(4).takeIf { it > 0 },
                    mimeType = mime,
                    canWrite = flags and DocumentsContract.Document.FLAG_SUPPORTS_WRITE != 0 ||
                        flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE != 0,
                    supportsRename = flags and DocumentsContract.Document.FLAG_SUPPORTS_RENAME != 0,
                )
            }
        } catch (_: Exception) { null }
    }

    fun children(context: Context, treeOrDocUri: Uri): List<Node>? {
        return try {
            val treeId = DocumentsContract.getTreeDocumentId(treeOrDocUri)
            val parentId = try {
                DocumentsContract.getDocumentId(treeOrDocUri)
            } catch (_: Exception) { treeId }
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeOrDocUri, parentId)
            val out = mutableListOf<Node>()
            context.contentResolver.query(childrenUri, COLUMNS, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val docId = c.getString(0) ?: continue
                    val mime = c.getString(2)
                    val flags = if (c.isNull(5)) 0 else c.getInt(5)
                    out.add(Node(
                        uri = DocumentsContract.buildDocumentUriUsingTree(treeOrDocUri, docId),
                        name = c.getString(1) ?: "(unnamed)",
                        isFolder = mime == DocumentsContract.Document.MIME_TYPE_DIR,
                        size = if (c.isNull(3)) null else c.getLong(3),
                        modifiedAt = if (c.isNull(4)) null else c.getLong(4).takeIf { it > 0 },
                        mimeType = mime,
                        canWrite = flags and DocumentsContract.Document.FLAG_SUPPORTS_WRITE != 0 ||
                            flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE != 0,
                        supportsRename = flags and DocumentsContract.Document.FLAG_SUPPORTS_RENAME != 0,
                    ))
                }
            } ?: return null
            out
        } catch (_: Exception) { null }
    }

    // Names reaching a provider are sanitised at this choke point:
    // a server/SAF/picker display name can never carry path
    // components into a create/rename (Batch C).
    fun createFolder(context: Context, parentUri: Uri, name: String): Uri? =
        runCatching {
            DocumentsContract.createDocument(
                context.contentResolver, toDocumentUri(parentUri),
                DocumentsContract.Document.MIME_TYPE_DIR, safeChildName(name))
        }.getOrNull()

    fun createFile(context: Context, parentUri: Uri, mime: String, name: String): Uri? =
        runCatching {
            DocumentsContract.createDocument(
                context.contentResolver, toDocumentUri(parentUri), mime,
                safeChildName(name))
        }.getOrNull()

    fun rename(context: Context, uri: Uri, newName: String): Boolean =
        renameToUri(context, uri, newName) != null

    /** Rename returning the document's new URI (providers may change
     *  the document id on rename), or null when refused. */
    fun renameToUri(context: Context, uri: Uri, newName: String): Uri? =
        runCatching {
            DocumentsContract.renameDocument(context.contentResolver,
                toDocumentUri(uri), safeChildName(newName))
        }.getOrNull()

    fun delete(context: Context, uri: Uri): Boolean {
        // Folder delete: remove children first (providers may not recurse).
        val n = node(context, uri)
        if (n != null && n.isFolder) {
            children(context, uri)?.forEach { delete(context, it.uri) }
        }
        return runCatching {
            DocumentsContract.deleteDocument(context.contentResolver, toDocumentUri(uri))
        }.getOrDefault(false)
    }

    /** Tree URI -> document URI of its root; document URI passes through. */
    fun toDocumentUri(uri: Uri): Uri {
        return try {
            DocumentsContract.getDocumentId(uri)
            uri
        } catch (_: Exception) {
            DocumentsContract.buildDocumentUriUsingTree(
                uri, DocumentsContract.getTreeDocumentId(uri))
        }
    }
}
