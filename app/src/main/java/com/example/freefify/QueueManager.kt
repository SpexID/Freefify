package com.example.freefify

object QueueManager {
    private val queue = mutableListOf<Song>()
    private val listeners = mutableListOf<(List<Song>) -> Unit>()

    fun add(song: Song): Boolean {
        if (queue.any { it.id == song.id }) return false
        queue.add(song)
        notifyListeners()
        return true
    }

    fun remove(song: Song) {
        queue.removeAll { it.id == song.id }
        notifyListeners()
    }

    fun clear() {
        queue.clear()
        notifyListeners()
    }

    fun moveUp(index: Int): Boolean {
        if (index <= 0 || index >= queue.size) return false
        val item = queue.removeAt(index)
        queue.add(index - 1, item)
        notifyListeners()
        return true
    }

    fun moveDown(index: Int): Boolean {
        if (index < 0 || index >= queue.size - 1) return false
        val item = queue.removeAt(index)
        queue.add(index + 1, item)
        notifyListeners()
        return true
    }

    fun list(): List<Song> = queue.toList()
    fun count(): Int = queue.size
    fun isEmpty(): Boolean = queue.isEmpty()

    /** Ambil lagu pertama di queue (FIFO), sekaligus hapus dari queue */
    fun pollFirst(): Song? {
        if (queue.isEmpty()) return null
        val first = queue.removeAt(0)
        notifyListeners()
        return first
    }

    fun addListener(listener: (List<Song>) -> Unit) {
        listeners.add(listener)
        listener(queue.toList())
    }

    fun removeListener(listener: (List<Song>) -> Unit) {
        listeners.remove(listener)
    }

    private fun notifyListeners() {
        val snapshot = queue.toList()
        listeners.forEach { it(snapshot) }
    }
}