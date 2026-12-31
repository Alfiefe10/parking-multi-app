package com.alfiefe.parking.backup

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File
import java.io.FileNotFoundException

/** La carpeta que ha elegido el usuario para las copias automáticas. */
class BackupFolder(private val resolver: ContentResolver, private val tree: Uri) {
    private val folderId: String = DocumentsContract.getTreeDocumentId(tree)

    /** «Backups/Parking», sin el nombre interno del almacenamiento. */
    val name: String get() = folderId.substringAfter(':').ifEmpty { folderId }

    /** Guarda la copia del día y borra las suyas más viejas. No toca ningún otro archivo. */
    fun save(copy: File, day: String) {
        val name = "$PREFIX$day.zip"
        val target = list()[name]
            ?: DocumentsContract.createDocument(resolver, document(folderId), "application/zip", name)
            ?: throw FileNotFoundException(name)
        val out = resolver.openOutputStream(target, "wt") ?: throw FileNotFoundException(name)
        out.use { copy.inputStream().use { input -> input.copyTo(it) } }

        val mine = list().filterKeys(OWN::matches).toSortedMap(reverseOrder())
        mine.values.drop(KEEP).forEach { DocumentsContract.deleteDocument(resolver, it) }
    }

    private fun list(): Map<String, Uri> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, folderId)
        val columns = arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_DOCUMENT_ID)
        val cursor = resolver.query(children, columns, null, null, null) ?: throw FileNotFoundException(folderId)
        return cursor.use {
            buildMap { while (it.moveToNext()) put(it.getString(0), document(it.getString(1))) }
        }
    }

    private fun document(id: String) = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    companion object {
        const val KEEP = 10
        private const val PREFIX = "ParkingMulti-auto-"
        private val OWN = Regex("""ParkingMulti-auto-\d{4}-\d\d-\d\d\.zip""")
    }
}
