// From https://github.com/mihonapp/mihon
// Copyright Mihon and Tachiyomi contributors, Apache-2.0
package eu.kanade.tachiyomi.network

interface ProgressListener {
    fun update(bytesRead: Long, contentLength: Long, done: Boolean)
}
