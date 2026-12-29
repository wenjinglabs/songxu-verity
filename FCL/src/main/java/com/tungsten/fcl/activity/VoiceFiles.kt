package com.tungsten.fcl.activity

import android.content.Context
import cn.songxu.download.ComponentFiles
import cn.songxu.download.ParallelFile
import cn.songxu.download.Transfer
import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.util.Collections
import java.util.zip.*

/** Only the signed index supplies sizes, file names and hashes. Ryan stays inside the user's mod. */
internal class VoiceFiles(context:Context, private val game:File) {
    private val app=context
    val root=File(app.noBackupFilesDir,"speech-1.13.3-v1")
    val ryan=File(root,"ryan-6")
    private val groups by lazy {
        app.assets.open("voice-parts.txt").bufferedReader().useLines { lines ->
            lines.map { it.split(" ") }.groupBy { it[3] }
        }
    }
    private val marker=File(root,"installed")
    fun installed()=marker.isFile
    fun prepare(job:Transfer) {
        check(root.mkdirs() || root.isDirectory)
        val missing=groups.filter { (name,parts) ->
            val f=File(root,name)
            val row=parts.first()
            Files.isSymbolicLink(f.toPath()) || f.canWrite() || !ParallelFile.valid(f,row[5].toLong(),row[4])
        }
        if(missing.isNotEmpty()) {
            marker.delete()
            val rows=missing.values.flatten().map { it.take(3).joinToString(" ") }
            ComponentFiles.fetch(root,"下载离线语音",rows)
            job.phase("解压语音包","",missing.values.sumOf { it.first()[5].toLong() },true)
            for((name,parts) in missing) {
                val files=parts.map { File(root,it[2]+".bin") }
                val row=parts.first()
                val temp=File.createTempFile("voice",".tmp",root)
                try {
                    FileOutputStream(temp).use { output ->
                        check(temp.setReadOnly())
                        val streams=Collections.enumeration(files.map { it.inputStream() })
                        SequenceInputStream(streams).use { all ->
                            GZIPInputStream(all).use { unpack(it,output,job,row[5].toLong()) }
                        }
                        output.fd.sync()
                    }
                    check(ParallelFile.valid(temp,row[5].toLong(),row[4]))
                    Files.move(temp.toPath(),File(root,name).toPath(),ATOMIC_MOVE,REPLACE_EXISTING)
                    files.forEach { it.delete() }
                } finally { temp.delete() }
            }
        }
        if(!File(ryan,".ready").isFile) extractRyan(job)
        job.check()
        listOf("libonnxruntime.so","libsherpa-onnx-c-api.so","libsongxuvoice.so").forEach {
            System.load(File(root,it).absolutePath)
        }
        marker.createNewFile()
    }

    private fun extractRyan(job:Transfer) {
        val temp=File.createTempFile("piper",".zip",root)
        val stage=Files.createTempDirectory(root.toPath(),"ryan").toFile()
        try {
            ZipFile(File(game,"mods/verity-6.0.0.jar")).use { jar ->
                val entry=checkNotNull(jar.getEntry("assets/verity/tts/piper.zip"))
                check(entry.size in 1..90000000L)
                job.phase("读取黄豆原声","",entry.size,true)
                jar.getInputStream(entry).use { input ->
                    temp.outputStream().use { unpack(input,it,job,entry.size) }
                }
                check(ParallelFile.valid(temp,entry.size,"ec80023cb83c7086202defa5cb59ca3cfa3f141f1b568da0182c4896b523e700"))
            }
            ZipFile(temp).use { zip ->
                val entries=zip.entries().asSequence().filterNot { it.isDirectory }.toList()
                job.phase("准备黄豆原声","",entries.sumOf { it.size },true)
                for(entry in entries) {
                    val file=File(stage,entry.name)
                    check(file.canonicalPath.startsWith(stage.canonicalPath+File.separator))
                    file.parentFile!!.mkdirs()
                    zip.getInputStream(entry).use { input ->
                        file.outputStream().use { unpack(input,it,job,entry.size) }
                    }
                }
            }
            check(File(stage,"en_US-ryan-medium.onnx").isFile && File(stage,"espeak-ng-data/phondata").isFile)
            check(File(stage,".ready").createNewFile())
            Files.move(stage.toPath(),ryan.toPath(),ATOMIC_MOVE)
        } finally {
            temp.delete()
            stage.deleteRecursively()
        }
    }

    private fun unpack(input:InputStream, output:OutputStream, job:Transfer, limit:Long) {
        val buf=ByteArray(65536)
        var size=0L
        while(true) {
            job.check()
            val n=input.read(buf)
            if(n<0) break
            size+=n
            check(size<=limit)
            output.write(buf,0,n)
            job.advance(n.toLong())
        }
        check(size==limit)
    }
}
