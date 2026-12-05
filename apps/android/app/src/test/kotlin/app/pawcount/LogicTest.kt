package app.pawcount

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/* Unit tests for Logic.kt. They mirror tests/countdown.test.js so the web, Android and iOS apps agree. */
class LogicTest {
    private fun utc(y: Int, m: Int, d: Int, h: Int = 0, mi: Int = 0) = ZonedDateTime.of(y, m, d, h, mi, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli()
    private val now = utc(2030, 6, 1, 12, 0)
    private fun cd(target: String, created: Long = utc(2030, 1, 1), tz: String = "UTC", allDay: Boolean = false, yearly: Boolean = false, type: String = "custom", person: Person? = null) =
        Countdown("x", "t", type, target, tz, allDay, yearly, created, Dog("golden", "D"), "#E8A15C", DisplayMode.FULL, person = person)
    private fun at(daysLeft: Long, daysSince: Long) = cd(Instant.ofEpochMilli(now + daysLeft * DAY).toString().take(16), now - daysSince * DAY)

    @Test fun tokyoIsNineHoursAhead() {
        val k = compute(cd("2030-06-01T21:00", tz = "Asia/Tokyo"), now)
        assertEquals(utc(2030, 6, 1, 12, 0), k.target)
    }
    @Test fun daylightSavingNightIs23Hours() {
        val a = compute(cd("2030-03-09T12:00", tz = "America/New_York"), 0).target
        val b = compute(cd("2030-03-10T12:00", tz = "America/New_York"), 0).target
        assertEquals(23L, (b - a) / HOUR)
    }
    @Test fun stages() {
        assertEquals(Stage.NAP, compute(at(90, 10), now).stage)
        assertEquals(Stage.CURIOUS, compute(at(60, 40), now).stage)
        assertEquals(Stage.WAITING, compute(at(30, 70), now).stage)
        assertEquals(Stage.PACKING, compute(at(5, 5), now).stage)
        assertEquals(Stage.ZOOMIES, compute(cd("2030-06-02T08:00", utc(2030, 5, 1)), now).stage)
        assertEquals(Stage.TODAY, compute(cd("2030-06-01T20:00", utc(2030, 5, 1)), now).stage)
        assertEquals(Stage.MEMORY, compute(cd("2030-05-20T10:00", utc(2030, 4, 1)), now).stage)
    }
    @Test fun partsAndWeeks() {
        val k = compute(cd("2030-06-03T15:30", utc(2030, 5, 1)), now)
        assertEquals(Parts(2, 3, 30, 0), k.parts)
        val w = compute(cd("2030-06-18T12:00", utc(2030, 5, 1)), now)
        assertEquals(2 to 3, w.weeks to w.weekDays)
    }
    @Test fun birthdayRollsToNextYear() {
        val k = compute(cd("1990-03-05T00:00", allDay = true, yearly = true, created = utc(2030, 1, 1)), now)
        assertEquals(2031, k.occYear); assertEquals(Phase.UPCOMING, k.phase)
    }
    @Test fun celebratesAllDayThenRolls() {
        val c = cd("1990-03-05T00:00", allDay = true, yearly = true)
        val day = utc(2030, 3, 5, 15)
        assertEquals(Phase.TODAY, compute(c, day).phase)
        assertEquals(2031, compute(c, day + DAY).occYear)
    }
    @Test fun leapDayFallsBackTo28th() {
        val k = compute(cd("2028-02-29T00:00", allDay = true, yearly = true), utc(2030, 6, 1))
        assertEquals(28, Instant.ofEpochMilli(k.target).atZone(ZoneId.of("UTC")).dayOfMonth)
    }
    @Test fun ageTurning() {
        assertEquals(41, compute(cd("1990-03-05T00:00", allDay = true, yearly = true, type = "birthday", person = Person("M", 1990)), now).age)
    }
    @Test fun samplesCoverEveryStage() {
        val stages = makeSamples(now).map { compute(it, now).stage }.toSet()
        assertEquals(Stage.entries.toSet(), stages)
    }
    @Test fun reminderPlanHasOnePerDayInTheFuture() {
        val plan = planReminders(makeSamples(now), now)
        val days = plan.map { Instant.ofEpochMilli(it.at).atZone(ZoneId.systemDefault()).toLocalDate() }
        assertEquals(days.size, days.toSet().size)
        assertTrue(plan.all { it.at > now })
    }
    @Test fun hostileBackupIsCleaned() {
        val o = org.json.JSONObject("""{"id":"../x","title":"t","type":"nope","targetAt":"2031-01-01T10:00","timeZone":"Mars/Base","accent":"zzz","dog":{"breed":"x","name":"n","colors":{"fur":"bad"},"ears":"bad"},"memoryPhotos":["../../databases/x","ok-1.jpg"]}""")
        val c = countdownFromJson(o)
        assertEquals("custom", c.type); assertEquals("#E8A15C", c.accent); assertEquals("mutt", c.dog.breed); assertEquals(null, c.dog.furColor)
        assertEquals(listOf("ok-1.jpg"), c.photos); assertTrue(!c.id.contains("."))
    }
    @Test fun careCheckInIsOnePerDayAtTheChosenTime() {
        val plan = planCare(Settings(careReminders = true, careTime = "18:00"), listOf(cd("2031-01-01T10:00")), now)
        assertTrue(plan.size in 6..7); assertEquals(plan.size, plan.map { it.id }.toSet().size); assertTrue(plan.all { it.at > now })
        assertTrue(planCare(Settings(), emptyList(), now).isEmpty())
    }
    @Test fun monthlyRepeatNeverDrifts() {
        val c = cd("2030-01-31T09:00").copy(monthly = true)
        fun day(m: Int, d: Int) = Instant.ofEpochMilli(compute(c, utc(2030, m, d)).target).atZone(ZoneId.of("UTC")).toLocalDate().toString()
        assertEquals("2030-01-31", day(1, 10)); assertEquals("2030-02-28", day(2, 10)); assertEquals("2030-03-31", day(3, 5)); assertEquals("2030-04-30", day(4, 5))
    }
    @Test fun weeklyRepeatAndDogAge() {
        val c = cd("2030-01-05T09:00").copy(weekly = true)
        fun day(m: Int, d: Int) = Instant.ofEpochMilli(compute(c, utc(2030, m, d)).target).atZone(ZoneId.of("UTC")).toLocalDate().toString()
        assertEquals("2030-01-05", day(1, 3)); assertEquals("2030-01-12", day(1, 7)); assertEquals("2030-03-02", day(3, 1))
        assertEquals("3 years 2 months old", dogAgeText("2027-04-10", LocalDate.of(2030, 6, 15)))
        assertEquals("5 days old", dogAgeText("2030-06-10", LocalDate.of(2030, 6, 15)))
        assertEquals(null, dogAgeText("2031-01-01", LocalDate.of(2030, 6, 15)))
    }
    @Test fun careLogRoundTripAndCleaning() {
        val json = org.json.JSONObject("""{"countdowns":[],"log":[{"id":"a","kind":"weight","date":"2030-01-10","weight":16.04},{"kind":"hack","date":"2030-01-01"},{"kind":"weight","date":"2030-01-01","weight":-3},{"kind":"note","date":"bad"},{"id":"../x","kind":"note","date":"2030-01-02","note":"hi"}],"settings":{"weightUnit":"stone"}}""")
        val d = appDataFromJson(json)
        assertEquals(2, d.log.size); assertEquals(16.0, d.log[0].weightKg!!, 0.001); assertTrue(!d.log[1].id.contains("."))
        assertEquals("kg", d.settings.weightUnit)
        assertEquals(d.log, appDataFromJson(d.toJson()).log)
    }
    @Test fun careFollowUpSchedulesTheNextOne() {
        val e = LogEntry("a", "vaccine", "2030-03-10", "Rabies")
        val c = careFollowUp(e, 12, "Scott", emptyList(), LocalDate.of(2030, 3, 10))!!
        assertEquals("Scott's vaccine: Rabies", c.title); assertEquals("2031-03-10T09:00", c.targetAt); assertTrue(c.yearly && c.allDay)
        assertTrue(careFollowUp(e, 1, "Scott", emptyList(), LocalDate.of(2030, 3, 10))!!.monthly)
        assertEquals(null, careFollowUp(e, 3, "Scott", emptyList(), LocalDate.of(2030, 12, 1)))
        assertEquals(c.id, careFollowUp(e, 12, "Scott", listOf(c), LocalDate.of(2030, 3, 10))!!.id)
    }
    @Test fun badDateIsRejected() {
        val o = org.json.JSONObject("""{"id":"a","title":"t","type":"custom","targetAt":"tomorrow","dog":{"breed":"mutt","name":"n"}}""")
        assertTrue(runCatching { countdownFromJson(o) }.isFailure)
    }
    @Test fun backupRoundTrip() {
        val data = AppData(true, makeSamples(now))
        val back = appDataFromJson(data.toJson())
        assertEquals(data.countdowns.size, back.countdowns.size)
        assertEquals(data.countdowns[0].title, back.countdowns[0].title)
    }
}
