package com.kare

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import eu.kanade.tachiyomi.source.model.SChapter
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="tr-rTR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotificationTest {
    private val app:Application get()=RuntimeEnvironment.getApplication()
    private val manager get()=app.getSystemService(NotificationManager::class.java)
    private fun enable() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(manager).setNotificationsEnabled(true)
        app.optionsStore.edit().putBoolean(CHAPTERS,true).putBoolean(EXTENSIONS,true).apply()
    }

    @Test fun localizedDownloadInBackground() {
        app.optionsStore.edit().putString("locale","en").apply()
        app.loadLanguage()
        try {
            enable()
            val series=Shelf(app).save(Series("test",7,"Demo","/demo","Example"),true)
            val releases=Releases(app)
            fun chapter(i:Int)=SChapter.create().apply { name="Chapter $i";url="/$i" }
            releases.record(series,listOf(chapter(1)))
            Alerts(app).chapters(series,releases.record(series,listOf(chapter(2),chapter(1))))
            val notification=manager.activeNotifications.single().notification
            assertEquals("Chapter 2",notification.extras.getString(Notification.EXTRA_TEXT))
            assertEquals(listOf("Mark as read","View chapters","Download"),notification.actions.map { it.title.toString() })
        } finally {
            app.optionsStore.edit().remove("locale").apply()
            app.loadLanguage()
        }
    }

    @Test fun groupBySeriesAndMarkOnlyListedChapters() {
        enable()
        val shelf=Shelf(app)
        val series=shelf.save(Series("test",7,"Deneme","/train","Son Tren",total=5,unread=5),true)
        val releases=Releases(app)
        val alerts=Alerts(app)
        fun checkChapters(top:Int) {
            val chapters=(top downTo 53).map { i -> SChapter.create().apply { name="Chapter $i";url="/$i" } }
            alerts.chapters(series,releases.record(series,chapters))
        }
        checkChapters(53)
        assertTrue(manager.activeNotifications.isEmpty())
        checkChapters(55)
        val old=manager.activeNotifications.single().notification
        checkChapters(57)
        checkChapters(57)
        val notification=manager.activeNotifications.single().notification
        assertEquals("Son Tren",notification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Bölüm 54, 55, 56, 57",notification.extras.getString(Notification.EXTRA_TEXT))
        assertEquals(listOf("Okundu olarak işaretle","Bölümleri gör","İndir"),notification.actions.map { it.title.toString() })
        assertEquals("download",shadowOf(notification.actions[2].actionIntent).savedIntent.action)
        assertEquals("view",shadowOf(notification.contentIntent).savedIntent.action)
        val receiver=ChapterAction()
        receiver.onReceive(app,shadowOf(old.actions[0].actionIntent).savedIntent)
        assertTrue(shelf.finished(series).isEmpty())
        receiver.onReceive(app,shadowOf(notification.actions[0].actionIntent).savedIntent)
        assertEquals(setOf("/54","/55","/56","/57"),shelf.finished(series))
        assertEquals(1,shelf.find(series.key)!!.unread)
        assertTrue(manager.activeNotifications.isEmpty())
        app.optionsStore.edit().putBoolean("private",true).apply()
        checkChapters(58)
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test fun dismissedUpdatesStaySilentUntilNewVersion() {
        val alerts=Alerts(app)
        val repo=Repo("https://example.org/index.pb","Test","")
        fun scan(version:Long) {
            val entry=Listing("Kare","test","https://example.org/1.apk".toHttpUrl(),"1",version,emptySet(),"",false)
            alerts.extensions(Scan(listOf(Upgrade(repo,entry)),0))
        }
        scan(2)
        assertTrue(manager.activeNotifications.isEmpty())
        enable()
        scan(2)
        assertEquals(EXTENSIONS,manager.activeNotifications.single().notification.channelId)
        manager.cancelAll()
        scan(2)
        assertTrue(manager.activeNotifications.isEmpty())
        scan(3)
        assertEquals("Kare",manager.activeNotifications.single().notification.extras.getString(Notification.EXTRA_TEXT))
        alerts.clear(EXTENSIONS)
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test fun settingsAreOptional() {
        val ctrl=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=ctrl.get()
        assertFalse(a.optionsStore.getBoolean(CHAPTERS,false))
        assertFalse(a.optionsStore.getBoolean(EXTENSIONS,false))
        enable()
        a.notificationSettings()
        shadowOf(Looper.getMainLooper()).idle()
        val decor=a.window.decorView
        val bmp=Bitmap.createBitmap(decor.width,decor.height,Bitmap.Config.ARGB_8888)
        decor.draw(Canvas(bmp))
        File("build/notifications.png").outputStream().use { Format.PNG.write(bmp,it) }
        a.onRequestPermissionsResult(NOTIFY_REQUEST,arrayOf(Manifest.permission.POST_NOTIFICATIONS),intArrayOf(-1))
        assertFalse(a.optionsStore.getBoolean(CHAPTERS,false))
        assertFalse(a.optionsStore.getBoolean(EXTENSIONS,false))
        ctrl.pause().stop().destroy()
    }
}
