package com.tungsten.fcl.activity

import cn.songxu.download.ParallelFile
import cn.songxu.download.Transfer
import com.tungsten.fcl.activity.MobileGl.Mode
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPOutputStream

class MobileGlTest {
    @Test fun separateBackendsSameCore() {
        val dir=File("/data/user/0/example/no_backup/mobilegl/hash")
        for((mode,backend) in listOf(Mode.GLES to "DirectGLES", Mode.VULKAN to "DirectVulkan")) {
            val r=MobileGl.renderer(mode,dir)
            assertEquals("$dir/libMobileGL.so",r.getGLPath())
            assertEquals(r.getGLPath(),r.getEGLPath())
            assertEquals("opengles3",r.pojavRendererId)
            assertTrue(r.pojavEnv!!.containsAll(listOf("MOBILEGL_BACKEND_TYPE=$backend",
                "POJAVEXEC_EGL=$dir/libMobileGL.so","MOBILEGL_TRANSPORT=monolith","LIBGL_ES=3")))
        }
    }
    @Test fun capabilityAndDefault() {
        val device=MobileGl.Device(true,false)
        assertFalse(device.supports(Mode.VULKAN))
        assertTrue(device.supports(Mode.GLES))
        assertTrue(MobileGl.Device(false,false).supports(Mode.DEFAULT))
        assertTrue(MobileGl.Device(false,true).supports(Mode.VULKAN))
        val original=MobileGl.renderer(Mode.GLES,File("/test"))
        assertSame(original,MobileGl.resolve(PlayPerformance.VERSION,original))
        assertSame(original,MobileGl.resolve("other",original))
        assertFalse(MobileGl.failed(original,0L))
    }
    @Test fun signedIndex() {
        val rows=MobileGlParts.blocks.map { it.split(' ') }
        assertEquals(13,rows.size)
        assertEquals(MobileGlParts.DOWNLOAD,rows.sumOf { it[1].toLong() })
        assertTrue(rows.all { it.size==3 && it[0]=="MobileGL" && it[1].toInt() in 1..524288 &&
            it[2].matches(Regex("[0-9a-f]{64}")) })
    }
    @Test fun invalidAndCancelledDownloadNeverReplaceActiveCore() {
        val dir=Files.createTempDirectory("mobilegl-test").toFile()
        val job=Transfer.begin("core")
        try {
            val core=File(dir,"libMobileGL.so").apply { writeText("old") }
            val part=File(dir,"test.bin")
            GZIPOutputStream(part.outputStream()).use { it.write(byteArrayOf(1,2,3)) }
            assertThrows(IllegalStateException::class.java) { MobileGl.install(core,listOf(part),job) }
            job.stop()
            assertThrows(Transfer.Stopped::class.java) { MobileGl.install(core,listOf(part),job) }
            assertEquals("old",core.readText())
            assertEquals(2,dir.listFiles()!!.size)
        } finally {
            job.finish()
            dir.deleteRecursively()
        }
    }
    @Test fun installReleasePayloadWhenProvided() {
        val path=System.getenv("SONGXU_TEST_MOBILEGL_BLOCKS") ?: return
        val files=MobileGlParts.blocks.map {
            val (_,size,sha)=it.split(" ")
            File(path,"$sha.bin").also { file->assertTrue(ParallelFile.valid(file,size.toLong(),sha)) }
        }
        val dir=Files.createTempDirectory("mobilegl-real").toFile()
        val job=Transfer.begin("core")
        try {
            val core=File(dir,"libMobileGL.so")
            MobileGl.install(core,files,job)
            assertFalse(core.canWrite())
            assertTrue(ParallelFile.valid(core,18489136L,"a3e8af971b1204aa421455625d4770f692346396221861a501a9d6ef5cf05944"))
        } finally {
            job.finish()
            dir.deleteRecursively()
        }
    }
}
