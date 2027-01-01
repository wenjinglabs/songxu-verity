package com.tungsten.fcl.activity

internal data class PagePart(val revision: Long, val size: Int, val digest: String) {
    init {
        require(revision>0 && size in 1..131072 && digest.matches(Regex("[a-f0-9]{64}")))
    }
}
internal data class PageCatalog(val serial: Long, val pages: Map<String,PagePart>) {
    init { require(serial>0 && pages.isNotEmpty()) }

    // A catalog is a complete snapshot. Rollbacks require a newly signed, higher revision.
    fun accepts(next: PageCatalog): Boolean =
        next==this || (next.serial>serial && pages.all { (route, old) ->
            val part=next.pages[route]
            part!=null && (part==old || part.revision>old.revision)
        })
}

internal fun validatedRows(defaults: Array<Array<String>>, rows: Array<Array<String>>): List<List<String>> {
    require(rows.size in 1..40)
    val slots=defaults.filter { it[0]=="slot" }.map { it[1] }
    val remaining=slots.toMutableSet()
    val result=rows.map { row ->
        require(row.size in 2..3 && row.all { it.length in 1..480 })
        when (row[0]) {
            "slot" -> require(row.size==2 && remaining.remove(row[1]))
            "info" -> require(row.size==3 && row[1].length<=48)
            "note" -> require(row.size==2)
            else -> error("Unsupported row")
        }
        row.toList()
    }
    require(remaining.isEmpty())
    return result
}
