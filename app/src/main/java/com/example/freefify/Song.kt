package com.example.freefify

data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val uri: String,
    var isDownloaded: Boolean = false
)