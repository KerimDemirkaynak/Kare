package com.kare

import android.content.Context
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.security.MessageDigest

internal fun digest(key:String):String {
    val alphabet="0123456789abcdef"
    val bytes=MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
    return buildString(64) {
        for(byte in bytes) {
            append(alphabet[(byte.toInt() and 255) ushr 4])
            append(alphabet[byte.toInt() and 15])
        }
    }
}

@Serializable
internal data class Series(
    val pkg:String, val sourceId:Long, val sourceName:String, val url:String, val title:String,
    val cover:String?=null, val author:String?=null, val artist:String?=null,
    val description:String?=null, val genres:List<String> = emptyList(), val status:Int=0,
    val memo:JsonObject=JsonObject(emptyMap()), val score:Int?=null,
    val saved:Long=0, val visited:Long=0, val chapter:String?=null,
    val chapterName:String?=null, val page:Int=0, val count:Int=0,
    val total:Int=0, val unread:Int=0
) {
    val key get()="$sourceId/$url"
    val creators get()=listOfNotNull(author,artist).filter { it.isNotBlank() }.distinct().joinToString(" • ")
    fun manga()=SManga.create().also {
        it.title=title; it.url=url; it.thumbnail_url=cover; it.author=author; it.artist=artist
        it.description=description; it.genres=genres; it.status=status; it.memo=memo
    }
    fun enrich(m:SManga) = copy(
        title=m.title.ifBlank { title },cover=m.thumbnail_url?.takeIf(String::isNotBlank) ?: cover,
        author=m.author?.takeIf(String::isNotBlank) ?: author, artist=m.artist?.takeIf(String::isNotBlank) ?: artist,
        description=m.description?.takeIf(String::isNotBlank) ?: description,
        genres=m.genres.ifEmpty { genres },status=m.status.takeIf { it!=SManga.UNKNOWN } ?: status,
        memo=if(m.memo.isEmpty()) memo else m.memo,score=m.rating?.score ?: score)
    companion object {
        fun from(pkg:String,source:Source,m:SManga)=Series(pkg,source.id,source.name,m.url,m.title).enrich(m)
    }
}

internal class Shelf(context:Context) {
    private val items=context.getSharedPreferences("series",0)
    private val marks=context.getSharedPreferences("finished",0)
    private val reader=context.getSharedPreferences("reader",0)
    private val json=Json { ignoreUnknownKeys=true }
    private fun parse(s:String?)=s?.let { runCatching { json.decodeFromString<Series>(it) }.getOrNull() }
    fun all()=items.all.values.mapNotNull { parse(it as? String) }
    fun find(key:String)=parse(items.getString(key,null))
    fun write(s:Series):Series {
        val edit=items.edit()
        if(s.visited==0L && s.saved==0L) edit.remove(s.key)
        else edit.putString(s.key,json.encodeToString(Series.serializer(),s))
        edit.apply()
        return s
    }
    fun removeHistory(s:Series)=write(s.copy(visited=0))
    fun save(s:Series,yes:Boolean)=write(s.copy(saved=if(yes) System.currentTimeMillis() else 0L))
    fun finished(s:Series)=marks.getStringSet(s.key,emptySet()).orEmpty().toSet()
    fun mark(s:Series,urls:Collection<String>,done:Boolean):Series {
        val old=finished(s)
        val next=if(done) old+urls else old-urls.toSet()
        marks.edit().putStringSet(s.key,next).apply()
        if(!done) {
            val edit=reader.edit()
            urls.forEach { edit.remove("page."+digest(s.key+"/"+it)) }
            edit.apply()
        }
        return write(s.copy(unread=(s.unread+old.size-next.size).coerceIn(0,s.total),
            page=if(!done && s.chapter in urls) 0 else s.page))
    }
    fun progress(s:Series,ch:SChapter,index:Int,count:Int):Series {
        val updated=s.copy(visited=System.currentTimeMillis(),chapter=ch.url,chapterName=ch.name,page=index,count=count)
        return if(index==count-1 && ch.url !in finished(s)) mark(updated,listOf(ch.url),true) else write(updated)
    }

    // 0.2.1 stored pages by the same SHA-256 key but had no series index.
    fun sync(s:Series,chapters:List<SChapter>):Series {
        val read=finished(s)
        val current=s.copy(total=chapters.size,unread=chapters.count { it.url !in read })
        if(current.chapter!=null) return write(current)
        if(reader.all.keys.none { it.startsWith("page.") }) return write(current)
        for(ch in chapters) {
            val page=reader.getInt("page."+digest(s.key+"/"+ch.url),-1)
            if(page>=0) return write(current.copy(chapter=ch.url,chapterName=ch.name,page=page))
        }
        return write(current)
    }
}

internal fun SChapter.locked()=contentAccess==SChapter.ContentAccess.Locked ||
    contentAccess is SChapter.ContentAccess.Scheduled

// Source order is newest first. UI sorting never changes reading order.
internal fun nextChapter(list:List<SChapter>,last:String?,read:Set<String>):Int? {
    val here=list.indexOfFirst { it.url==last }
    fun available(i:Int)=!list[i].locked() && list[i].url !in read
    if(here>=0) {
        if(available(here)) return here
        (here-1 downTo 0).firstOrNull(::available)?.let { return it }
    }
    return list.indices.reversed().firstOrNull(::available)
}
