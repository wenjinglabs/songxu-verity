package com.tungsten.fcl.activity

import org.junit.Assert.*
import org.junit.Test

class PageCatalogTest {
    private val a=PagePart(1,640,"a".repeat(64))
    private val b=a.copy(revision=2,digest="b".repeat(64))
    private val current=PageCatalog(7,mapOf("Help" to a,"Home" to b))
    private val defaults=arrayOf(arrayOf("slot","main"))

    @Test fun onlyAdvanceChangedPages() {
        assertTrue(current.accepts(current))
        assertTrue(current.accepts(PageCatalog(8,current.pages+("Help" to b))))
        assertFalse(current.accepts(PageCatalog(7,current.pages+("Help" to b))))
        assertFalse(current.accepts(PageCatalog(9,current.pages+("Help" to b.copy(revision=1)))))
    }
    @Test fun cannotForgetOrDowngrade() {
        assertFalse(current.accepts(PageCatalog(6,current.pages)))
        assertFalse(current.accepts(PageCatalog(8,mapOf("Help" to b))))
        assertFalse(current.accepts(PageCatalog(8,current.pages+("Home" to a))))
    }
    @Test fun invalidFilesAndRows() {
        assertTrue(runCatching { a.copy(size=131073) }.isFailure)
        assertTrue(runCatching { a.copy(digest="../file") }.isFailure)
        for (row in listOf(arrayOf("slot","main"),arrayOf("slot","other"),arrayOf("url","test"),arrayOf("note",""))) {
            assertTrue(runCatching { validatedRows(defaults,defaults+row) }.isFailure)
        }
        assertTrue(runCatching { validatedRows(defaults,arrayOf(arrayOf("note","no main"))) }.isFailure)
    }
    @Test fun layoutIsPinned() {
        val raw=defaults+arrayOf("info","标题","内容")
        val layout=validatedRows(defaults,raw)
        raw[1][1]="改动"
        assertEquals("标题",layout[1][1])
    }
}
