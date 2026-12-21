package com.bas080.notificationreminders.receivers

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.app.RemoteInput
import com.bas080.notificationreminders.data.PuntDatabase
import com.bas080.notificationreminders.data.ReminderEntity
import com.bas080.notificationreminders.services.ReminderNotificationListenerService
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CreateReminderReceiverTest {

    @org.junit.Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        runBlocking { PuntDatabase.getInstance(context).reminderDao().deleteAll() }
        context.getSharedPreferences("reminders_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        ReminderNotificationListenerService.lastTriggeredMap.clear()
        ReminderNotificationListenerService.activePostedReminders.clear()
    }

    @Test
    fun testCreateReminderShowsSuccessToast() {
        val context = RuntimeEnvironment.getApplication()
        val receiver = CreateReminderReceiver()

        val results = Bundle().apply {
            putCharSequence(ReminderNotificationListenerService.KEY_TEXT_REPLY, "Buy apples")
        }
        val intent = Intent(ReminderNotificationListenerService.ACTION_CREATE_REMINDER)
        RemoteInput.addResultsToIntent(
            arrayOf(RemoteInput.Builder(ReminderNotificationListenerService.KEY_TEXT_REPLY).build()),
            intent,
            results
        )

        receiver.onReceive(context, intent)

        assertEquals("Reminder created", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun testCreateReminderUpdatesStatusNotificationDirectly() {
        val context = RuntimeEnvironment.getApplication()
        Robolectric.buildService(ReminderNotificationListenerService::class.java).create().get()

        val receiver = CreateReminderReceiver()
        val results = Bundle().apply {
            putCharSequence(ReminderNotificationListenerService.KEY_TEXT_REPLY, "Buy apples #notify")
        }
        val intent = Intent(ReminderNotificationListenerService.ACTION_CREATE_REMINDER)
        RemoteInput.addResultsToIntent(
            arrayOf(RemoteInput.Builder(ReminderNotificationListenerService.KEY_TEXT_REPLY).build()),
            intent,
            results
        )

        receiver.onReceive(context, intent)

        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val shadowNM = org.robolectric.Shadows.shadowOf(notificationManager)
        runBlocking {
            withTimeout(5000L) {
                var reminderPosted = false
                while (!reminderPosted) {
                    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                    val notification = shadowNM.getNotification(ReminderNotificationListenerService.NOTIFICATION_ID)
                    val lines = notification?.extras?.getCharSequenceArray(android.app.Notification.EXTRA_TEXT_LINES)
                    reminderPosted = lines?.any { it.toString() == "Buy apples #notify" } == true
                    if (!reminderPosted) delay(10)
                }
            }
        }
        val statusNotif = shadowNM.getNotification(ReminderNotificationListenerService.NOTIFICATION_ID)
        org.junit.Assert.assertNotNull("Creating a reminder should directly update status notification", statusNotif)
        val textLines = statusNotif.extras.getCharSequenceArray(android.app.Notification.EXTRA_TEXT_LINES)
        assertEquals(1, textLines!!.size)
        assertEquals("Buy apples #notify", textLines[0].toString())
    }

    @Test
    fun testCreateReminderEmptyShowsFailureToast() {
        val context = RuntimeEnvironment.getApplication()
        val receiver = CreateReminderReceiver()

        val results = Bundle().apply {
            putCharSequence(ReminderNotificationListenerService.KEY_TEXT_REPLY, "   ")
        }
        val intent = Intent(ReminderNotificationListenerService.ACTION_CREATE_REMINDER)
        RemoteInput.addResultsToIntent(
            arrayOf(RemoteInput.Builder(ReminderNotificationListenerService.KEY_TEXT_REPLY).build()),
            intent,
            results
        )

        receiver.onReceive(context, intent)

        assertEquals("Failed to create reminder: Text cannot be empty", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun testDoneReminderShowsSuccessToastAndPreservesSnooze() {
        val context = RuntimeEnvironment.getApplication()
        val dao = PuntDatabase.getInstance(context).reminderDao()
        val futureSnooze = System.currentTimeMillis() + 60000L
        runBlocking {
            dao.insert(ReminderEntity(text = "Buy milk", snoozeUntil = futureSnooze))
        }

        val receiver = CreateReminderReceiver()

        val intent = Intent(ReminderNotificationListenerService.ACTION_DONE_REMINDER).apply {
            putExtra(ReminderNotificationListenerService.EXTRA_REMINDER_TEXT, "Buy milk")
        }

        receiver.onReceive(context, intent)

        assertEquals("Reminder marked done", ShadowToast.getTextOfLatestToast())

        val storedTask = runBlocking { dao.getReminderByText("Buy milk") }
        assertNotNull("Task should still exist in Room", storedTask)
        assertEquals(futureSnooze, storedTask!!.snoozeUntil)
        assertTrue("Task should be marked done", storedTask.isDone)
    }

    @Test
    fun testSnoozeReminderShowsSuccessToastAndSetsSnoozeTimestamp() {
        val context = RuntimeEnvironment.getApplication()
        val receiver = CreateReminderReceiver()

        val intent = Intent(ReminderNotificationListenerService.ACTION_SNOOZE_REMINDER).apply {
            putExtra(ReminderNotificationListenerService.EXTRA_REMINDER_TEXT, "Buy milk")
        }

        receiver.onReceive(context, intent)

        assertEquals("Reminder punted for 1 hour", ShadowToast.getTextOfLatestToast())
        val dao = PuntDatabase.getInstance(context).reminderDao()
        val snoozeUntil = runBlocking { dao.getReminderByText("Buy milk")?.snoozeUntil ?: 0L }
        org.junit.Assert.assertTrue("Snooze timestamp should be in the future", snoozeUntil > System.currentTimeMillis())
    }

    @Test
    fun testSnoozeWithSelectedDuration() {
        val context = RuntimeEnvironment.getApplication()
        val receiver = CreateReminderReceiver()

        val results = Bundle().apply {
            putCharSequence(ReminderNotificationListenerService.KEY_SNOOZE_REPLY, "15m")
        }
        val intent = Intent(ReminderNotificationListenerService.ACTION_SNOOZE_REMINDER).apply {
            putExtra(ReminderNotificationListenerService.EXTRA_REMINDER_TEXT, "Buy bread")
        }
        RemoteInput.addResultsToIntent(
            arrayOf(RemoteInput.Builder(ReminderNotificationListenerService.KEY_SNOOZE_REPLY).build()),
            intent,
            results
        )

        receiver.onReceive(context, intent)

        assertEquals("Reminder punted for 15 minutes", ShadowToast.getTextOfLatestToast())

        val freqPrefs = context.getSharedPreferences("snooze_freq_prefs", Context.MODE_PRIVATE)
        val timestamp = freqPrefs.getLong("15m", 0L)
        org.junit.Assert.assertTrue("Timestamp for 15m snooze choice should be positive", timestamp > 0L)
    }

    @Test
    fun testParseSnoozeDurationHelper() {
        val (ms15m, label15m) = CreateReminderReceiver.parseSnoozeDuration("15m")!!
        assertEquals(15 * 60 * 1000L, ms15m)
        assertEquals("15 minutes", label15m)

        val (ms4h, label4h) = CreateReminderReceiver.parseSnoozeDuration("4h")!!
        assertEquals(4 * 60 * 60 * 1000L, ms4h)
        assertEquals("4 hours", label4h)

        val (ms24h, label24h) = CreateReminderReceiver.parseSnoozeDuration("24h")!!
        assertEquals(24 * 60 * 60 * 1000L, ms24h)
        assertEquals("24 hours", label24h)

        val (ms1d, label1d) = CreateReminderReceiver.parseSnoozeDuration("1d")!!
        assertEquals(24 * 60 * 60 * 1000L, ms1d)
        assertEquals("24 hours", label1d)

        val (ms2w, label2w) = CreateReminderReceiver.parseSnoozeDuration("2w")!!
        assertEquals(2 * 7 * 24 * 60 * 60 * 1000L, ms2w)
        assertEquals("2 weeks", label2w)

        // Absolute time test with fixed base timestamp e.g. 12:00 PM today
        val baseCal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 12)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val baseMillis = baseCal.timeInMillis

        // "18:00" from 12:00 -> 6 hours later today
        val (ms1800, label1800) = CreateReminderReceiver.parseSnoozeDuration("18:00", baseMillis)!!
        assertEquals(6 * 60 * 60 * 1000L, ms1800)
        assertEquals("today at 18:00", label1800)

        // "1800" (no colon) from 12:00 -> 6 hours later today
        val (ms1800NoColon, label1800NoColon) = CreateReminderReceiver.parseSnoozeDuration("1800", baseMillis)!!
        assertEquals(6 * 60 * 60 * 1000L, ms1800NoColon)
        assertEquals("today at 18:00", label1800NoColon)

        // "7pm" from 12:00 -> 7 hours later today (19:00)
        val (ms7pm, label7pm) = CreateReminderReceiver.parseSnoozeDuration("7pm", baseMillis)!!
        assertEquals(7 * 60 * 60 * 1000L, ms7pm)
        assertEquals("today at 19:00", label7pm)

        // "1am" from 12:00 PM -> 13 hours later tomorrow (01:00)
        val (ms1am, label1am) = CreateReminderReceiver.parseSnoozeDuration("1am", baseMillis)!!
        assertEquals(13 * 60 * 60 * 1000L, ms1am)
        assertEquals("tomorrow at 01:00", label1am)
    }

    @Test
    fun testParseSnoozeDurationInvalidInputsReturnNull() {
        org.junit.Assert.assertNull(CreateReminderReceiver.parseSnoozeDuration("5s"))
        org.junit.Assert.assertNull(CreateReminderReceiver.parseSnoozeDuration("invalid_text"))
        org.junit.Assert.assertNull(CreateReminderReceiver.parseSnoozeDuration("0m"))
    }

    @Test
    fun testSnoozeWithInvalidDurationShowsErrorToast() {
        val context = RuntimeEnvironment.getApplication()
        val receiver = CreateReminderReceiver()

        val results = Bundle().apply {
            putCharSequence(ReminderNotificationListenerService.KEY_SNOOZE_REPLY, "5s")
        }
        val intent = Intent(ReminderNotificationListenerService.ACTION_SNOOZE_REMINDER).apply {
            putExtra(ReminderNotificationListenerService.EXTRA_REMINDER_TEXT, "Buy milk")
        }
        RemoteInput.addResultsToIntent(
            arrayOf(RemoteInput.Builder(ReminderNotificationListenerService.KEY_SNOOZE_REPLY).build()),
            intent,
            results
        )

        receiver.onReceive(context, intent)

        assertEquals("Failed to punt: Invalid duration entered", ShadowToast.getTextOfLatestToast())
        val dao = PuntDatabase.getInstance(context).reminderDao()
        assertNull("No reminder should be stored for invalid duration", runBlocking { dao.getReminderByText("Buy milk") })
    }

    @Test
    fun testParseWeekdaySnoozeDuration() {
        // Fix base timestamp at Wednesday, March 12, 2025 at 10:00 AM
        val cal = java.util.Calendar.getInstance().apply {
            set(2025, java.util.Calendar.MARCH, 12, 10, 0, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val nowMillis = cal.timeInMillis

        // "Mon" / "monday" from Wednesday -> next Monday (March 17) at 09:00 AM = 119 hours later
        val (msMon, labelMon) = CreateReminderReceiver.parseSnoozeDuration("Mon", nowMillis)!!
        assertEquals(119 * 60 * 60 * 1000L, msMon)
        assertEquals("Monday at 09:00", labelMon)

        val (msMonday, labelMonday) = CreateReminderReceiver.parseSnoozeDuration("monday", nowMillis)!!
        assertEquals(119 * 60 * 60 * 1000L, msMonday)
        assertEquals("Monday at 09:00", labelMonday)

        // "fri 18:00" from Wednesday -> Friday (March 14) at 18:00 = 56 hours later
        val (msFri18, labelFri18) = CreateReminderReceiver.parseSnoozeDuration("fri 18:00", nowMillis)!!
        assertEquals(56 * 60 * 60 * 1000L, msFri18)
        assertEquals("Friday at 18:00", labelFri18)

        // "Friday 6pm" from Wednesday -> Friday (March 14) at 18:00 = 56 hours later
        val (msFri6pm, labelFri6pm) = CreateReminderReceiver.parseSnoozeDuration("Friday 6pm", nowMillis)!!
        assertEquals(56 * 60 * 60 * 1000L, msFri6pm)
        assertEquals("Friday at 18:00", labelFri6pm)

        assertEquals("mon", CreateReminderReceiver.canonicalizeSnoozeChoice("Mon"))
        assertEquals("mon", CreateReminderReceiver.canonicalizeSnoozeChoice("monday"))
        assertEquals("fri 18:00", CreateReminderReceiver.canonicalizeSnoozeChoice("Fri 18:00"))
        assertEquals("fri 18:00", CreateReminderReceiver.canonicalizeSnoozeChoice("Friday 6pm"))
    }

    @Test
    fun testCanonicalizeSnoozeChoice() {
        assertEquals("18:00", CreateReminderReceiver.canonicalizeSnoozeChoice("6pm"))
        assertEquals("18:00", CreateReminderReceiver.canonicalizeSnoozeChoice("1800"))
        assertEquals("18:00", CreateReminderReceiver.canonicalizeSnoozeChoice("18:00"))
        assertEquals("06:00", CreateReminderReceiver.canonicalizeSnoozeChoice("6am"))
        assertEquals("15m", CreateReminderReceiver.canonicalizeSnoozeChoice("15 mins"))
        assertEquals("1h", CreateReminderReceiver.canonicalizeSnoozeChoice("1 hour"))
        assertEquals("24h", CreateReminderReceiver.canonicalizeSnoozeChoice("1d"))
        assertEquals("24h", CreateReminderReceiver.canonicalizeSnoozeChoice("24h"))
        org.junit.Assert.assertNull(CreateReminderReceiver.canonicalizeSnoozeChoice("5s"))
    }

    @Test
    fun testParseCompositeSnoozeDuration() {
        // Fix base timestamp at Monday, October 12, 2026 at 10:00 AM
        val cal = java.util.Calendar.getInstance().apply {
            set(2026, java.util.Calendar.OCTOBER, 12, 10, 0, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val nowMillis = cal.timeInMillis

        // "2d 1800": Monday 10:00 AM + 2 days = Wednesday 10:00 AM; then until 18:00 = Wednesday 18:00 (56 hours total)
        val (ms2d1800, _) = CreateReminderReceiver.parseSnoozeDuration("2d 1800", nowMillis)!!
        assertEquals(56 * 60 * 60 * 1000L, ms2d1800)

        // "1d 2h 15m": Monday 10:00 AM + 1d 2h 15m = Tuesday 12:15 PM (26 hours 15 mins = 94,500,000 ms)
        val (msComposite1, _) = CreateReminderReceiver.parseSnoozeDuration("1d 2h 15m", nowMillis)!!
        assertEquals((26 * 60 * 60 * 1000L) + (15 * 60 * 1000L), msComposite1)

        // "2d 7pm": Monday 10:00 AM + 2d = Wednesday 10:00 AM; then 7pm (19:00) = Wednesday 19:00 (57 hours total)
        val (ms2d7pm, _) = CreateReminderReceiver.parseSnoozeDuration("2d 7pm", nowMillis)!!
        assertEquals(57 * 60 * 60 * 1000L, ms2d7pm)

        assertEquals("2d 18:00", CreateReminderReceiver.canonicalizeSnoozeChoice("2d 1800"))
        assertEquals("24h 2h 15m", CreateReminderReceiver.canonicalizeSnoozeChoice("1d 2h 15m"))
    }

    @Test
    fun testParseDateSnoozeDuration() {
        // Fix base timestamp at Monday, October 12, 2026 at 10:00 AM
        val cal = java.util.Calendar.getInstance().apply {
            set(2026, java.util.Calendar.OCTOBER, 12, 10, 0, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val nowMillis = cal.timeInMillis

        // "10/25/2026": October 25, 2026 at 09:00 AM
        val targetCal = java.util.Calendar.getInstance().apply {
            set(2026, java.util.Calendar.OCTOBER, 25, 9, 0, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val expectedMs = targetCal.timeInMillis - nowMillis

        val (msDate, _) = CreateReminderReceiver.parseSnoozeDuration("10/25/2026", nowMillis)!!
        assertEquals(expectedMs, msDate)
    }

    @Test
    fun testAllWeekdaysAndInvalidTimes() {
        val cal = java.util.Calendar.getInstance().apply {
            set(2025, java.util.Calendar.MARCH, 12, 10, 0, 0) // Wednesday
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val now = cal.timeInMillis

        // Test all days of the week
        val days = listOf("tue", "tuesday", "wed", "wednesday", "thu", "thursday", "sat", "saturday", "sun", "sunday")
        for (d in days) {
            val res = CreateReminderReceiver.parseSnoozeDuration(d, now)
            org.junit.Assert.assertNotNull("Weekday '$d' should parse", res)
        }

        // Test time variations on weekday
        org.junit.Assert.assertNotNull(CreateReminderReceiver.parseSnoozeDuration("mon 12am", now))
        org.junit.Assert.assertNotNull(CreateReminderReceiver.parseSnoozeDuration("mon 12pm", now))
        org.junit.Assert.assertNotNull(CreateReminderReceiver.parseSnoozeDuration("mon 1800", now))
        org.junit.Assert.assertNotNull(CreateReminderReceiver.parseSnoozeDuration("mon 9", now))

        // Test invalid time variations on weekday
        org.junit.Assert.assertNull(CreateReminderReceiver.parseSnoozeDuration("mon 25:00", now))
        org.junit.Assert.assertNull(CreateReminderReceiver.parseSnoozeDuration("mon 13pm", now))
        org.junit.Assert.assertNull(CreateReminderReceiver.parseSnoozeDuration("mon invalidtime", now))

        // Test weekday when target day is today (Wed at 10 AM)
        val todayFuture = CreateReminderReceiver.parseSnoozeDuration("wed 18:00", now)
        org.junit.Assert.assertNotNull(todayFuture)
        assertEquals(8 * 60 * 60 * 1000L, todayFuture!!.first) // 10 AM to 6 PM = 8 hours

        val todayPast = CreateReminderReceiver.parseSnoozeDuration("wed 08:00", now)
        org.junit.Assert.assertNotNull(todayPast)
        assertTrue("Passed time today should wrap to next week (+7 days)", todayPast!!.first > 6 * 24 * 60 * 60 * 1000L)
    }

    @Test
    fun testAllDateFormatsAndTimes() {
        val cal = java.util.Calendar.getInstance().apply {
            set(2026, java.util.Calendar.OCTOBER, 12, 10, 0, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val now = cal.timeInMillis

        org.junit.Assert.assertNotNull(CreateReminderReceiver.parseSnoozeDuration("2026-10-25", now))
        org.junit.Assert.assertNotNull(CreateReminderReceiver.parseSnoozeDuration("2026/10/25", now))
        org.junit.Assert.assertNotNull(CreateReminderReceiver.parseSnoozeDuration("10/25/2026 12am", now))
        org.junit.Assert.assertNotNull(CreateReminderReceiver.parseSnoozeDuration("10/25/2026 12pm", now))
        org.junit.Assert.assertNotNull(CreateReminderReceiver.parseSnoozeDuration("10/25/2026 1800", now))
        org.junit.Assert.assertNotNull(CreateReminderReceiver.parseSnoozeDuration("10/25/2026 9", now))

        // Invalid month/day numbers
        org.junit.Assert.assertNull(CreateReminderReceiver.parseSnoozeDuration("13/25/2026", now))
        org.junit.Assert.assertNull(CreateReminderReceiver.parseSnoozeDuration("10/35/2026", now))
        org.junit.Assert.assertNull(CreateReminderReceiver.parseSnoozeDuration("10/25/2026 25:00", now))

        // Date in past without year -> wraps to next year
        val pastDate = CreateReminderReceiver.parseSnoozeDuration("01/01", now)
        org.junit.Assert.assertNotNull("Past date without year should wrap to next year", pastDate)
        assertTrue(pastDate!!.first > 0)
    }

    @Test
    fun testAllCanonicalizeSnoozeChoiceOptions() {
        assertEquals("1h", CreateReminderReceiver.canonicalizeSnoozeChoice(""))
        assertEquals("1h", CreateReminderReceiver.canonicalizeSnoozeChoice(null))
        assertEquals("15m", CreateReminderReceiver.canonicalizeSnoozeChoice("15min"))
        assertEquals("4h", CreateReminderReceiver.canonicalizeSnoozeChoice("4 hrs"))
        assertEquals("4h", CreateReminderReceiver.canonicalizeSnoozeChoice("4hour"))
        assertEquals("24h", CreateReminderReceiver.canonicalizeSnoozeChoice("1 day"))
        assertEquals("24h", CreateReminderReceiver.canonicalizeSnoozeChoice("1day"))
        assertEquals("1w", CreateReminderReceiver.canonicalizeSnoozeChoice("1w"))
        assertEquals("1w", CreateReminderReceiver.canonicalizeSnoozeChoice("1 week"))
        assertEquals("1w", CreateReminderReceiver.canonicalizeSnoozeChoice("1week"))
        assertEquals("1w", CreateReminderReceiver.canonicalizeSnoozeChoice("w"))
        assertEquals("1M", CreateReminderReceiver.canonicalizeSnoozeChoice("1M"))
        assertEquals("1M", CreateReminderReceiver.canonicalizeSnoozeChoice("1 month"))
        assertEquals("1M", CreateReminderReceiver.canonicalizeSnoozeChoice("1month"))
        assertEquals("1M", CreateReminderReceiver.canonicalizeSnoozeChoice("M"))
        assertEquals("3M", CreateReminderReceiver.canonicalizeSnoozeChoice("3M"))
        assertEquals("3M", CreateReminderReceiver.canonicalizeSnoozeChoice("3 months"))
        assertEquals("00:00", CreateReminderReceiver.canonicalizeSnoozeChoice("12am"))
        assertEquals("12:00", CreateReminderReceiver.canonicalizeSnoozeChoice("12pm"))
        assertEquals("09:00", CreateReminderReceiver.canonicalizeSnoozeChoice("900"))
        org.junit.Assert.assertNull(CreateReminderReceiver.canonicalizeSnoozeChoice("1d invalid_token"))
    }

    @Test
    fun testCustomSnoozeHintFormat() {
        val context = RuntimeEnvironment.getApplication()
        val hint = CreateReminderReceiver.getSnoozeCustomHint(context)
        org.junit.Assert.assertTrue("Custom hint should start with 'e.g. 15m, 18:00, Mon, or '", hint.startsWith("e.g. 15m, 18:00, Mon, or "))
    }

    @Test
    fun testParseRecurrenceDuration() {
        val now = System.currentTimeMillis()

        val parse1 = CreateReminderReceiver.parseRecurrenceDuration("Water plants #every 1d", now)
        assertNotNull(parse1)
        assertEquals(24 * 60 * 60 * 1000L, parse1!!.first)

        val parse2 = CreateReminderReceiver.parseRecurrenceDuration("Take vitamins #every(12h)", now)
        assertNotNull(parse2)
        assertEquals(12 * 60 * 60 * 1000L, parse2!!.first)

        val parse3 = CreateReminderReceiver.parseRecurrenceDuration("Clean kitchen #every:30m", now)
        assertNotNull(parse3)
        assertEquals(30 * 60 * 1000L, parse3!!.first)

        val parse4 = CreateReminderReceiver.parseRecurrenceDuration("Check status #repeat 4h #work", now)
        assertNotNull(parse4)
        assertEquals(4 * 60 * 60 * 1000L, parse4!!.first)

        val parse5 = CreateReminderReceiver.parseRecurrenceDuration("Buy groceries", now)
        org.junit.Assert.assertNull(parse5)

        val parse6 = CreateReminderReceiver.parseRecurrenceDuration("Message everyone tomorrow", now)
        org.junit.Assert.assertNull(parse6)

        val parseMultiple = CreateReminderReceiver.parseRecurrenceDuration("Workout #every 2d #every 12h #repeat 1w", now)
        assertNotNull(parseMultiple)
        assertEquals(12 * 60 * 60 * 1000L, parseMultiple!!.first)

        // Test month duration disambiguation: 1M (month = 30d) vs 1m (minute)
        val parseMinute = CreateReminderReceiver.parseRecurrenceDuration("Quick check #every 1m", now)
        assertNotNull(parseMinute)
        assertEquals(60 * 1000L, parseMinute!!.first)

        val parseMonthUpper = CreateReminderReceiver.parseRecurrenceDuration("Monthly rent #every 1M", now)
        assertNotNull(parseMonthUpper)
        assertEquals(30 * 24 * 60 * 60 * 1000L, parseMonthUpper!!.first)

        val parseMonthParenthesis = CreateReminderReceiver.parseRecurrenceDuration("Review finances #every(1M)", now)
        assertNotNull(parseMonthParenthesis)
        assertEquals(30 * 24 * 60 * 60 * 1000L, parseMonthParenthesis!!.first)

        val parse3Months = CreateReminderReceiver.parseRecurrenceDuration("Quarterly checkup #repeat 3M", now)
        assertNotNull(parse3Months)
        assertEquals(3 * 30 * 24 * 60 * 60 * 1000L, parse3Months!!.first)

        // Test weekday recurrence evaluation selecting nearest day
        // Fixed base timestamp at Thursday, March 13, 2025 at 10:00 AM
        val thuCal = java.util.Calendar.getInstance().apply {
            set(2025, java.util.Calendar.MARCH, 13, 10, 0, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val thuNow = thuCal.timeInMillis
        // On Thu, #everyWed is 6 days away (March 19 09:00), #everyFri is 1 day away (March 14 09:00).
        val parseDays = CreateReminderReceiver.parseRecurrenceDuration("Task #everyWed #everyFri", thuNow)
        assertNotNull(parseDays)
        val friCal = java.util.Calendar.getInstance().apply {
            set(2025, java.util.Calendar.MARCH, 14, 9, 0, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val expectedFriMs = friCal.timeInMillis - thuNow
        assertEquals(expectedFriMs, parseDays!!.first)
    }

    @Test
    fun testParseNotifyDurations() {
        val now = System.currentTimeMillis()

        val list1 = CreateReminderReceiver.parseNotifyDurations("Meeting #notify 1d", now)
        assertEquals(1, list1.size)
        assertEquals(24 * 60 * 60 * 1000L, list1[0].first)

        val listMultiple = CreateReminderReceiver.parseNotifyDurations("Appointment #notify 1d #notify(1h) #notify:15m", now)
        assertEquals(3, listMultiple.size)
        assertEquals(24 * 60 * 60 * 1000L, listMultiple[0].first)
        assertEquals(60 * 60 * 1000L, listMultiple[1].first)
        assertEquals(15 * 60 * 1000L, listMultiple[2].first)
    }

    @Test
    fun testActionDoneReminderRecurring() {
        val context = RuntimeEnvironment.getApplication()
        val dao = PuntDatabase.getInstance(context).reminderDao()
        runBlocking { dao.insert(ReminderEntity(text = "Water plants #every 1d")) }

        val receiver = CreateReminderReceiver()
        val intent = Intent(ReminderNotificationListenerService.ACTION_DONE_REMINDER).apply {
            putExtra(ReminderNotificationListenerService.EXTRA_REMINDER_TEXT, "Water plants #every 1d")
        }

        receiver.onReceive(context, intent)

        val storedTask = runBlocking { dao.getReminderByText("Water plants #every 1d") }
        assertTrue("Recurring task should exist in Room", storedTask != null)
        assertFalse("Recurring task should not be done", storedTask!!.isDone)

        val snoozeTime = storedTask.snoozeUntil ?: 0L
        assertTrue("Snooze timestamp should be set in future", snoozeTime > System.currentTimeMillis())
    }
}
