package com.imswiming.alarm

import android.app.NotificationManager
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

private const val LONG_TEXT =
    "Take the blue folder to the meeting, ring the supplier about the late delivery, " +
        "water the plants on the deck, and do not forget the very last word: pineapple"

/** Runs on an emulator: real system alarms, real ringing screen. */
@RunWith(AndroidJUnit4::class)
class AlarmOnDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val store = AlarmStore(context)

    @Before fun setUp() {
        device.executeShellCommand("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS")
        CalendarSync.PERMISSIONS.forEach { device.executeShellCommand("pm grant ${context.packageName} $it") }
        device.wakeUp()
        device.executeShellCommand("wm dismiss-keyguard")
        store.all().forEach {
            Scheduler.cancel(context, it.id)
            store.delete(it.id)
        }
    }

    @After fun tearDown() {
        context.stopService(Intent(context, AlarmService::class.java))
        device.wakeUp()
        device.pressHome()
    }

    private fun find(selector: BySelector, timeout: Long = 15_000): UiObject2 {
        val found = device.wait(Until.findObject(selector), timeout)
        assertNotNull("Not on screen: $selector", found)
        return found
    }

    private fun scrollTo(selector: BySelector): UiObject2 {
        repeat(6) {
            device.wait(Until.findObject(selector), 2_000)?.let { return it }
            val x = device.displayWidth / 2
            device.swipe(x, device.displayHeight * 3 / 4, x, device.displayHeight / 4, 30)
        }
        return find(selector)
    }

    private fun screenshot(name: String) {
        device.waitForIdle()
        device.executeShellCommand("screencap -p /sdcard/Download/$name.png")
    }

    private fun ringSoon(alarm: Alarm) {
        store.save(alarm)
        // Screen off, so the alarm has to wake the phone by itself.
        device.pressHome()
        device.sleep()
        Scheduler.setAt(context, alarm.id, System.currentTimeMillis() + 8_000)
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!condition()) {
            assertTrue(what, System.currentTimeMillis() < end)
            Thread.sleep(200)
        }
    }

    private fun waitUntil40(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 40_000
        while (!condition()) {
            assertTrue(what, System.currentTimeMillis() < end)
            Thread.sleep(200)
        }
    }

    @Test fun ringsWithScreenOffShowsFullTextAndDismisses() {
        ringSoon(Alarm(1, 7, 0, label = LONG_TEXT))
        // Only the full-screen alarm puts the length on the button.
        find(By.textStartsWith("Snooze 10"), 40_000)
        find(By.textContains("pineapple"))
        assertTrue("screen is off", device.isScreenOn)
        screenshot("ringing")
        find(By.text("Dismiss")).click()
        waitUntil("still ringing") { Ringing.alarms.value.isEmpty() }
        assertTrue("not marked done", store.get(1)!!.isDone)
        // Kept for a day, then deleted.
        store.purgeDone(System.currentTimeMillis())
        assertNotNull(store.get(1))
        store.purgeDone(System.currentTimeMillis() + KEEP_DONE_MS)
        assertNull(store.get(1))
    }

    @Test fun fillsTheScreenWhileThePhoneIsInUse() {
        device.executeShellCommand("appops set ${context.packageName} SYSTEM_ALERT_WINDOW allow")
        store.save(Alarm(6, 7, 0, label = LONG_TEXT))
        // Screen on and on the home screen, where Android alone would only show a banner.
        device.pressHome()
        Scheduler.setAt(context, 6, System.currentTimeMillis() + 8_000)
        find(By.textStartsWith("Snooze 10"), 40_000)
        // Long enough for a banner to drop down, if there were one.
        Thread.sleep(4_000)
        assertNull("banner over the alarm screen", device.findObject(By.text("Snooze")))
        screenshot("ringing-in-use")
        find(By.text("Dismiss")).click()
        waitUntil("still ringing") { Ringing.alarms.value.isEmpty() }
    }

    @Test fun alarmsAtTheSameTimeStack() {
        store.save(Alarm(7, 7, 0, label = "Feed the cat"))
        store.save(Alarm(8, 7, 0, label = "Put the bins out"))
        device.pressHome()
        device.sleep()
        val time = System.currentTimeMillis() + 8_000
        Scheduler.setAt(context, 7, time)
        Scheduler.setAt(context, 8, time)
        waitUntil40("both ringing") { Ringing.alarms.value.size == 2 }
        find(By.text("Feed the cat"))
        find(By.text("Put the bins out"))
        screenshot("ringing-stacked")
        device.findObjects(By.text("Dismiss")).first().click()
        waitUntil("one should be left") { Ringing.alarms.value.size == 1 }
        find(By.text("Dismiss")).click()
        waitUntil("still ringing") { Ringing.alarms.value.isEmpty() }
    }

    @Test fun snoozeKeepsAlarmPending() {
        ringSoon(Alarm(2, 7, 0, label = "Snooze me"))
        find(By.textStartsWith("Snooze 10"), 40_000).click()
        waitUntil("not snoozed") { (store.get(2)?.snoozeUntil ?: 0) > System.currentTimeMillis() }
        assertTrue(store.get(2)!!.enabled)
        Scheduler.cancel(context, 2)
    }

    @Test fun reminderShowsAsNotification() {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.cancelAll()
        val soon = LocalDateTime.now().plusMinutes(1)
        val alarm = Alarm(
            4, 7, 0, label = LONG_TEXT, date = soon.toLocalDate().plusDays(1),
            reminders = listOf(Reminder(1, soon.hour, soon.minute)),
        )
        store.save(alarm)
        Scheduler.apply(context, alarm)
        val end = System.currentTimeMillis() + 100_000
        while (manager.activeNotifications.none { it.id == 2004 }) {
            assertTrue("no reminder notification", System.currentTimeMillis() < end)
            Thread.sleep(500)
        }
        device.openNotification()
        find(By.textStartsWith("Tomorrow at"))
        screenshot("reminder")
        manager.cancelAll()
        device.pressBack()
        Scheduler.cancel(context, 4)
    }

    /** A local calendar standing in for the Google one, which an emulator doesn't have. */
    private fun makeCalendar(): Uri {
        val uri = Calendars.CONTENT_URI.buildUpon()
            .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
            .appendQueryParameter(Calendars.ACCOUNT_NAME, "test")
            .appendQueryParameter(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            .build()
        val values = ContentValues().apply {
            put(Calendars.ACCOUNT_NAME, "test")
            put(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(Calendars.NAME, "test")
            put(Calendars.CALENDAR_DISPLAY_NAME, "Test calendar")
            put(Calendars.CALENDAR_ACCESS_LEVEL, Calendars.CAL_ACCESS_OWNER)
            put(Calendars.OWNER_ACCOUNT, "test")
        }
        return ContentUris.withAppendedId(uri, ContentUris.parseId(context.contentResolver.insert(uri, values)!!))
    }

    private fun events(): List<Pair<String, String?>> {
        val found = mutableListOf<Pair<String, String?>>()
        context.contentResolver.query(
            Events.CONTENT_URI, arrayOf(Events.TITLE, Events.RRULE), "${Events.DELETED} = 0", null, null,
        )!!.use { while (it.moveToNext()) found += it.getString(0) to it.getString(1) }
        return found
    }

    @Test fun calendarFollowsTheTickBoxAndDelete() {
        val calendar = makeCalendar()
        try {
            store.calendarId = ContentUris.parseId(calendar)
            val days = setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)
            store.save(Alarm(5, 7, 0, label = "Bins", days = days, everyWeeks = 2, date = LocalDate.now()))
            CalendarSync.sync(context)
            CalendarSync.sync(context)
            assertEquals(listOf("Bins" to "FREQ=WEEKLY;INTERVAL=2;WKST=MO;BYDAY=MO,FR"), events())

            store.save(store.get(5)!!.copy(showInCalendar = false))
            CalendarSync.sync(context)
            assertTrue("unticked but still there", events().isEmpty())

            store.save(store.get(5)!!.copy(showInCalendar = true))
            CalendarSync.sync(context)
            assertEquals(1, events().size)
            CalendarSync.remove(context, store.get(5)!!)
            assertTrue("deleted but still there", events().isEmpty())

            // A finished one-off keeps its event until the app deletes it a day later.
            store.save(Alarm(9, 7, 0, label = "Dentist", date = LocalDate.now().plusDays(1)))
            CalendarSync.sync(context)
            store.save(store.get(9)!!.copy(enabled = false, doneAt = System.currentTimeMillis()))
            CalendarSync.sync(context)
            assertEquals(1, events().count { it.first == "Dentist" })
            store.save(store.get(9)!!.copy(doneAt = System.currentTimeMillis() - KEEP_DONE_MS))
            Scheduler.cleanUp(context)
            assertNull(store.get(9))
            assertTrue("expired but still there", events().none { it.first == "Dentist" })
        } finally {
            context.contentResolver.delete(calendar, null, null)
            store.calendarId = -1
        }
    }

    @Test fun addsAlarmsIntoSeparateLists() {
        store.save(
            Alarm(3, 9, 30, date = LocalDate.now().plusDays(40), label = LONG_TEXT),
        )
        context.startActivity(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        find(By.text("+")).click()
        find(By.text("Save"))
        screenshot("editor")
        scrollTo(By.text("Add reminder")).click()
        find(By.text("New reminder"))
        screenshot("reminder-dialog")
        find(By.text("Add")).click()
        scrollTo(By.textStartsWith("The day before at"))
        screenshot("editor-bottom")
        find(By.text("Save")).click()
        find(By.text("Every day"))
        screenshot("repeating-list")
        find(By.text("One-off")).click()
        find(By.textContains("pineapple"))
        screenshot("one-off-list")
    }
}
