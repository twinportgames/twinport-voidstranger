package io.github.twinportgames.voidstranger.data

import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.zip.ZipFile

/** A plain folder: only its top level counts (a Steam install keeps other things in subfolders such as steamapps). */
class DirSource(private val root: File) : ImportSource {
    override val label = root.name
    override fun list(): List<SourceFile> = root.listFiles()?.filter { it.isFile }?.map { SourceFile(it.name, it.length(), it) } ?: emptyList()
    override fun open(file: SourceFile): InputStream = FileInputStream(file.handle as File)
}

/** A zip file on disk (the app copies a picked zip to a temporary file first, because zip needs random access). */
class ZipFileSource(private val zip: File) : ImportSource {
    override val label = zip.name
    private val file = ZipFile(zip)
    override fun list(): List<SourceFile> = file.entries().asSequence().filter { !it.isDirectory }.map { SourceFile(it.name, it.size, it) }.toList()
    override fun open(file: SourceFile): InputStream = this.file.getInputStream(file.handle as java.util.zip.ZipEntry)
    fun close() = file.close()
}
