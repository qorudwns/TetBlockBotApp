package com.tetblock.bot

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs

data class Move(val rotations: Int, val dx: Int)

object TetrisAI {
    const val COLS = 10
    const val ROWS = 20
    private const val BLOCK_BRIGHTNESS_MIN = 125

    fun readBoard(bitmap: Bitmap, left: Float, top: Float, right: Float, bottom: Float): Array<IntArray> {
        val w = bitmap.width
        val h = bitmap.height
        val bLeft = w * left
        val bTop = h * top
        val cellW = (w * (right - left)) / COLS
        val cellH = (h * (bottom - top)) / ROWS

        val grid = Array(ROWS) { IntArray(COLS) }
        for (r in 0 until ROWS) {
            for (c in 0 until COLS) {
                val px = (bLeft + (c + 0.5f) * cellW).toInt().coerceIn(0, w - 1)
                val py = (bTop + (r + 0.5f) * cellH).toInt().coerceIn(0, h - 1)
                val pixel = bitmap.getPixel(px, py)
                val brightness = (Color.red(pixel) + Color.green(pixel) + Color.blue(pixel)) / 3
                grid[r][c] = if (brightness >= BLOCK_BRIGHTNESS_MIN) 1 else 0
            }
        }
        return grid
    }

    fun extractActivePiece(grid: Array<IntArray>): List<Pair<Int, Int>>? {
        val visited = Array(ROWS) { BooleanArray(COLS) }
        var startR = -1
        var startC = -1

        loop@ for (r in 0 until 6) {
            for (c in 0 until COLS) {
                if (grid[r][c] == 1) {
                    startR = r
                    startC = c
                    break@loop
                }
            }
        }
        if (startR == -1) return null

        val cells = mutableListOf<Pair<Int, Int>>()
        val queue = ArrayDeque<Pair<Int, Int>>()
        queue.add(startR to startC)
        visited[startR][startC] = true

        val dirs = arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
        while (queue.isNotEmpty()) {
            val (r, c) = queue.removeFirst()
            cells.add(r to c)
            for ((dr, dc) in dirs) {
                val nr = r + dr
                val nc = c + dc
                if (nr in 0 until ROWS && nc in 0 until COLS && !visited[nr][nc] && grid[nr][nc] == 1) {
                    visited[nr][nc] = true
                    queue.add(nr to nc)
                }
            }
        }

        if (cells.size != 4) return null
        for ((r, c) in cells) grid[r][c] = 0
        return cells
    }

    private fun normalize(cells: List<Pair<Int, Int>>): List<Pair<Int, Int>> {
        val minR = cells.minOf { it.first }
        val minC = cells.minOf { it.second }
        return cells.map { (r, c) -> (r - minR) to (c - minC) }
    }

    private fun rotateCW(cells: List<Pair<Int, Int>>): List<Pair<Int, Int>> {
        return normalize(cells.map { (r, c) -> c to -r })
    }

    private fun canPlace(board: Array<IntArray>, piece: List<Pair<Int, Int>>, offR: Int, offC: Int): Boolean {
        for ((r, c) in piece) {
            val nr = r + offR
            val nc = c + offC
            if (nc !in 0 until COLS || nr >= ROWS) return false
            if (nr >= 0 && board[nr][nc] == 1) return false
        }
        return true
    }

    private fun evaluate(board: Array<IntArray>): Double {
        var linesCleared = 0
        val newBoard = mutableListOf<IntArray>()
        for (r in 0 until ROWS) {
            if (board[r].all { it == 1 }) {
                linesCleared++
            } else {
                newBoard.add(board[r])
            }
        }
        while (newBoard.size < ROWS) {
            newBoard.add(0, IntArray(COLS))
        }

        val colHeights = IntArray(COLS)
        var holes = 0
        for (c in 0 until COLS) {
            var foundTop = false
            for (r in 0 until ROWS) {
                if (newBoard[r][c] == 1) {
                    if (!foundTop) {
                        colHeights[c] = ROWS - r
                        foundTop = true
                    }
                } else if (foundTop) {
                    holes++
                }
            }
        }

        var aggHeight = 0
        var bumpiness = 0
        var maxHeight = 0
        for (c in 0 until COLS) {
            aggHeight += colHeights[c]
            if (colHeights[c] > maxHeight) maxHeight = colHeights[c]
            if (c < COLS - 2) bumpiness += abs(colHeights[c] - colHeights[c + 1])
        }

        // 4줄(테트리스) 및 3줄 동시 클리어에 큰 가중치 부여
        val lineScore = when (linesCleared) {
            1 -> 4.0
            2 -> 14.0
            3 -> 50.0
            4 -> 220.0
            else -> 0.0
        }
        // 높이가 안전할 때(9칸 이하)는 오른쪽 끝 열을 우물로 비워두도록 유도
        val wellPenalty = if (maxHeight <= 9 && colHeights[COLS - 1] > 0) {
            colHeights[COLS - 1] * 2.0
        } else 0.0

        return lineScore - holes * 10.5 - bumpiness * 1.5 - aggHeight * 0.5 - wellPenalty
    }

    fun findBestMove(board: Array<IntArray>, activeCells: List<Pair<Int, Int>>): Move {
        val origMinC = activeCells.minOf { it.second }
        var current = normalize(activeCells)
        var bestScore = Double.NEGATIVE_INFINITY
        var bestRot = 0
        var bestCol = origMinC

        for (rot in 0 until 4) {
            val width = current.maxOf { it.second } + 1
            for (col in 0..(COLS - width)) {
                if (!canPlace(board, current, 0, col)) continue
                var row = 0
                while (canPlace(board, current, row + 1, col)) row++

                val sim = Array(ROWS) { r -> board[r].clone() }
                for ((pr, pc) in current) {
                    if (row + pr >= 0) sim[row + pr][col + pc] = 1
                }
                val score = evaluate(sim)
                if (score > bestScore) {
                    bestScore = score
                    bestRot = rot
                    bestCol = col
                }
            }
            current = rotateCW(current)
        }
        return Move(bestRot, bestCol - origMinC)
    }
}
