package com.kare

import android.graphics.Rect
import kotlinx.coroutines.*
import kotlin.math.*

private suspend fun attemptOcr(job:suspend ()->List<Fragment>):Result<List<Fragment>> =
    try { Result.success(job()) }
    catch(e:CancellationException) { throw e }
    catch(e:Exception) { Result.failure(e) }
    catch(e:LinkageError) { Result.failure(e) }

internal suspend fun together(primary:suspend ()->List<Fragment>,secondary:suspend ()->List<Fragment>) =
    coroutineScope {
        val google=async(Dispatchers.Default) { attemptOcr(primary) }
        val second=attemptOcr(secondary)
        val first=google.await()
        if(first.isFailure) second.getOrThrow()
        else mergeReadings(first.getOrThrow(),second.getOrNull().orEmpty())
    }

private fun overlaps(a:Rect,b:Rect):Boolean {
    val y=min(a.bottom,b.bottom)-max(a.top,b.top)
    val x=min(a.right,b.right)-max(a.left,b.left)
    return y>=min(a.height(),b.height())*.55 && x>=min(a.width(),b.width())*.46
}

// Compare competing readings of the same ink as a group. One engine can emit
// a whole line where the other emits two words or even two separate speakers.
internal fun mergeReadings(first:List<Fragment>,second:List<Fragment>):List<Fragment> {
    val all=first+second
    val parent=IntArray(all.size) { it }
    fun root(i:Int):Int {
        var node=i
        while(parent[node]!=node) {
            parent[node]=parent[parent[node]]
            node=parent[node]
        }
        return node
    }
    for(i in first.indices) for(j in second.indices)
        if(overlaps(first[i].box,second[j].box)) parent[root(first.size+j)]=root(i)

    fun score(lines:List<Fragment>):Double {
        val text=lines.joinToString(" ") { it.text }
        val letters=text.count { it.isLetterOrDigit() }
        val noise=text.count { !it.isLetterOrDigit() && it !in " ,.'’!?-:…\"()" }
        return letters*(.6+.4*lines.map { it.confidence }.average())-noise*1.8
    }
    val output=mutableListOf<Fragment>()
    for(group in all.indices.groupBy(::root).values) {
        val a=group.filter { it<first.size }.map { all[it] }
        val b=group.filter { it>=first.size }.map { all[it] }
        output+=when {
            a.isEmpty() -> b
            b.isEmpty() -> a
            b.size>a.size && score(b)>=score(a)*.88 -> b
            a.size>b.size && score(a)>=score(b)*.88 -> a
            score(b)>score(a) -> b
            else -> a
        }
    }
    return output.sortedWith(compareBy<Fragment> { it.box.centerY() }.thenBy { it.box.left })
}
