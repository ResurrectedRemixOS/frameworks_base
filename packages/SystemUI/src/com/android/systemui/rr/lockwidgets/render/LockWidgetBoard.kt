/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.rr.lockwidgets.render

data class LockBoardItem(val id: String, val size: Int)

object LockWidgetBoard {

    const val CIRCLE = 1
    const val PILL = 2
    const val WIDE = 3
    const val CARD = 4

    const val COLUMNS = 4
    const val MAX_ROWS = 4
    const val MAX_ITEMS = 16
    const val MAX_PAGES = 2
    const val CIRCLES_PER_ROW = 6

    const val QS_PREFIX = "qs/"
    const val APP_PREFIX = "app/"
    const val SHORTCUT_PREFIX = "sc/"

    const val DEFAULT = "wifi:2;bt:2;torch:1;data:1;ringer:1;hotspot:1"

    private val SIZES =
        mapOf(
            "battery" to intArrayOf(CIRCLE, PILL, CARD),
            "devices" to intArrayOf(PILL, WIDE),
            "alarm" to intArrayOf(PILL),
            "weather" to intArrayOf(CIRCLE, PILL, WIDE, CARD),
            "sunset" to intArrayOf(PILL),
            "event" to intArrayOf(PILL, WIDE),
            "steps" to intArrayOf(CIRCLE, PILL, CARD),
            "datause" to intArrayOf(PILL),
            "screentime" to intArrayOf(PILL),
            "world" to intArrayOf(PILL),
            "countdown" to intArrayOf(PILL, CARD),
            "media" to intArrayOf(CIRCLE, PILL, WIDE, CARD),
            "sound" to intArrayOf(PILL),
            "brightness" to intArrayOf(WIDE),
            "volume" to intArrayOf(WIDE),
            "torchlevel" to intArrayOf(PILL),
        )
    private val ANY = intArrayOf(CIRCLE, PILL)

    private val INFO =
        setOf(
            "battery",
            "devices",
            "alarm",
            "weather",
            "sunset",
            "event",
            "steps",
            "datause",
            "screentime",
            "world",
            "countdown",
        )

    class Cell(val index: Int, val item: LockBoardItem, val row: Int, val column: Float)

    class Row(val circles: Int) {
        val circlesOnly: Boolean
            get() = circles > 0
    }

    class Pack(val cells: List<Cell>, val rows: List<Row>)

    @JvmStatic fun sizesFor(id: String): IntArray = SIZES[id] ?: ANY

    @JvmStatic fun isInfo(id: String): Boolean = id in INFO

    @JvmStatic
    fun columns(size: Int): Int =
        when (size) {
            CIRCLE -> 1
            WIDE -> COLUMNS
            else -> 2
        }

    @JvmStatic fun rows(size: Int): Int = if (size == CARD) 2 else 1

    @JvmStatic
    fun parse(raw: String?): List<List<LockBoardItem>> {
        val pages = raw.orEmpty().split('|').take(MAX_PAGES).map(::parsePage)
        return pages.dropLastWhile { it.isEmpty() }.ifEmpty { listOf(emptyList()) }
    }

    private fun parsePage(raw: String): List<LockBoardItem> {
        val seen = HashSet<String>()
        return raw.split(';').mapNotNull { part ->
            val at = part.lastIndexOf(':')
            if (at <= 0) return@mapNotNull null
            val id = part.substring(0, at).trim()
            val sizes = sizesFor(id)
            val size = part.substring(at + 1).trim().toIntOrNull()
            if (id.isEmpty() || !seen.add(id)) null
            else LockBoardItem(id, if (size != null && size in sizes) size else sizes[0])
        }
    }

    @JvmStatic
    fun format(pages: List<List<LockBoardItem>>): String =
        pages
            .dropLastWhile { it.isEmpty() }
            .joinToString("|") { page -> page.joinToString(";") { "${it.id}:${it.size}" } }

    @JvmStatic
    fun fromSlots(main: String?, extras: String?, layout: Int): String {
        if (main == null && extras == null && layout == LockWidgetsGeometry.LAYOUT_PILLS_CIRCLES) {
            return DEFAULT
        }
        val ids =
            slots(main ?: "wifi,bt", 2) + slots(extras ?: "torch,data,ringer,hotspot", 4)
        val shown =
            when (layout) {
                LockWidgetsGeometry.LAYOUT_PILLS -> 2
                LockWidgetsGeometry.LAYOUT_GRID -> 4
                else -> 6
            }
        val pills =
            when (layout) {
                LockWidgetsGeometry.LAYOUT_CIRCLES -> 0
                LockWidgetsGeometry.LAYOUT_GRID -> 4
                else -> 2
            }
        return ids
            .take(shown)
            .mapIndexedNotNull { i, id ->
                if (id == "none") null else LockBoardItem(id, if (i < pills) PILL else CIRCLE)
            }
            .distinctBy { it.id }
            .let { format(listOf(it)) }
    }

    private fun slots(raw: String, count: Int): List<String> {
        val parts = raw.split(',').map { it.trim().ifEmpty { "none" } }
        return List(count) { parts.getOrElse(it) { "none" } }
    }

    @JvmStatic
    fun fits(items: List<LockBoardItem>): Boolean =
        items.size <= MAX_ITEMS && pack(items).rows.size <= MAX_ROWS

    @JvmStatic
    fun pack(items: List<LockBoardItem>): Pack {
        if (items.isEmpty()) return Pack(emptyList(), emptyList())
        val grid = ArrayList<IntArray>()
        val rowOf = IntArray(items.size)
        val columnOf = IntArray(items.size)

        fun free(row: Int, column: Int, w: Int, h: Int): Boolean {
            while (grid.size < row + h) grid.add(IntArray(COLUMNS) { -1 })
            for (r in row until row + h) {
                for (c in column until column + w) if (grid[r][c] >= 0) return false
            }
            return true
        }

        items.forEachIndexed { i, item ->
            val w = columns(item.size)
            val h = rows(item.size)
            var row = 0
            search@ while (true) {
                for (c in 0..COLUMNS - w) {
                    if (free(row, c, w, h)) {
                        for (r in row until row + h) {
                            for (x in c until c + w) grid[r][x] = i
                        }
                        rowOf[i] = row
                        columnOf[i] = c
                        break@search
                    }
                }
                row++
            }
        }

        val used = grid.indices.filter { r -> grid[r].any { it >= 0 } }
        val round = used.filter { r -> grid[r].all { it < 0 || items[it].size == CIRCLE } }
        val circles = round.flatMap { r -> grid[r].filter { it >= 0 } }.sorted()
        val groups = split(circles)

        val rows = ArrayList<Row>()
        val cells = ArrayList<Cell>(items.size)
        val rowIndex = HashMap<Int, Int>()
        for (r in used) {
            if (r in round) {
                if (r != round.first()) continue
                for (group in groups) {
                    group.forEachIndexed { at, i ->
                        cells.add(Cell(i, items[i], rows.size, at.toFloat()))
                    }
                    rows.add(Row(group.size))
                }
            } else {
                rowIndex[r] = rows.size
                rows.add(Row(0))
            }
        }

        val shift = centering(grid, used, round, items)
        items.forEachIndexed { i, item ->
            val r = rowIndex[rowOf[i]] ?: return@forEachIndexed
            cells.add(Cell(i, item, r, columnOf[i] + (shift[rowOf[i]] ?: 0f)))
        }
        return Pack(cells, rows)
    }

    private fun split(circles: List<Int>): List<List<Int>> {
        if (circles.isEmpty()) return emptyList()
        val rows = (circles.size + CIRCLES_PER_ROW - 1) / CIRCLES_PER_ROW
        val out = ArrayList<List<Int>>(rows)
        var from = 0
        for (r in 0 until rows) {
            val count = (circles.size - from + rows - r - 1) / (rows - r)
            out.add(circles.subList(from, from + count))
            from += count
        }
        return out
    }

    private fun centering(
        grid: List<IntArray>,
        used: List<Int>,
        round: List<Int>,
        items: List<LockBoardItem>,
    ): Map<Int, Float> {
        val out = HashMap<Int, Float>()
        val band = ArrayList<Int>()
        for (r in used) {
            if (r in round) continue
            band.add(r)
            val joined =
                grid.getOrNull(r + 1)?.let { next ->
                    (0 until COLUMNS).any {
                        grid[r][it] >= 0 &&
                            grid[r][it] == next[it] &&
                            items[grid[r][it]].size == CARD
                    }
                } == true
            if (joined) continue
            val width = band.maxOf { row -> grid[row].indexOfLast { it >= 0 } + 1 }
            for (row in band) out[row] = (COLUMNS - width) / 2f
            band.clear()
        }
        return out
    }
}
