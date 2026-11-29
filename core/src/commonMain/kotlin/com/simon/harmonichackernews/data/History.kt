package com.simon.harmonichackernews.data

enum class ReadSource { Unknown, Opened, ScrolledPast }

data class History(val id: Int, val created: Long, val source: ReadSource = ReadSource.Unknown)
