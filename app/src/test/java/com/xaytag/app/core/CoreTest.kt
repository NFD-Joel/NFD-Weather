package com.xaytag.app.core

import com.xaytag.app.Sample
import com.xaytag.app.Sample.Wet
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class CoreTest {
    private val zone = ZoneId.of("Europe/Lisbon")
    private val day = LocalDateTime.parse("2026-07-14T15:20")
    private fun ms(t: LocalDateTime) = t.atZone(zone).toInstant().toEpochMilli()
    private fun load(t: LocalDateTime = day, wet: List<Wet> = Sample.STORMY) = readForecast(Json.read(Sample.json(t, wet)), ms(t))
    private val on = Settings(storms = true, rains = true)
    private val clock = { t: LocalTime -> t.toString() }

    @Test fun reads() {
        val f = load()
        assertEquals(240, f.hours.size); assertEquals(10, f.days.size); assertEquals(zone, f.zone)
        // Der Dienst nennt den Regen am Ende der Stunde, die App am Anfang
        assertEquals(9.2, f.hours.first { it.rain > 0 }.rain, 0.0); assertEquals(18, f.hours.first { it.rain > 0 }.at.hour); assertEquals(Sky.STORM, sky(f.hours[18].code)); assertEquals(78.0, f.hours[18].gust, 0.0)
        assertEquals(day, f.at(day)!!.at); assertEquals(f.hours[15].uv, f.at(day)!!.uv, 0.0)
        // Altes "jetzt" zählt nicht mehr
        assertEquals(LocalDateTime.parse("2026-07-14T17:00"), f.at(day.withHour(17))!!.at)
        assertNull(f.at(day.plusDays(20)))
        assertEquals(15, f.next(day, 3).first().at.hour); assertEquals(24, f.of(day.toLocalDate().plusDays(1)).size)
        // Ein paar Tropfen machen keinen Regentag
        assertEquals(Sky.PARTLY, sky(f.days[6].code)); assertEquals(Sky.STORM, sky(f.days[7].code))
    }

    @Test fun gapsAndRubbish() {
        val cut = Sample.json(day).replace(Regex("(\"temperature_2m\":\\[(?:[-0-9.]+,){200})[^]]*"), "$1" + List(40) { "null" }.joinToString(","))
        assertEquals(200, readForecast(Json.read(cut), 0).hours.size)
        val bare = Sample.json(day).replace("\"current\":{", "\"older\":{"); assertNull(readForecast(Json.read(bare), 0).now)
        listOf("{}", "[]", "{\"error\":true,\"reason\":\"x\"}", "{\"timezone\":\"Nowhere/X\",\"hourly\":{},\"daily\":{}}").forEach { assertTrue(it, runCatching { readForecast(Json.read(it), 0) }.isFailure) }
        assertEquals(emptyList<Place>(), readPlaces(Json.read("{\"generationtime_ms\":0.5}")))
        val p = readPlaces(Json.read("""{"results":[{"id":2267057,"name":"Lisbon","latitude":38.71667,"longitude":-9.13333,"country":"Portugal","admin1":"Lisbon"},{"id":5,"name":"X"}]}""")).single()
        assertEquals(Place("g2267057", "Lisbon", "Portugal", 38.71667, -9.13333), p)
        assertTrue(forecastUrl(p.lat, p.lon).contains("latitude=38.72&longitude=-9.13&")); assertTrue(searchUrl(" São Tomé&x ").contains("name=S%C3%A3o+Tom%C3%A9%26x&"))
    }

    @Test fun events() {
        val f = load(); val s = storm(f, day, 60)!!
        assertEquals(Kind.STORM, s.kind); assertEquals(18, s.from.hour); assertEquals(19, s.to.hour)
        assertEquals("Thunderstorm around 18:00", title(s, day, clock)); assertEquals("Gusts up to 78 km/h, 9.2 mm of rain", text(s, day, "km/h", clock))
        val r = rain(f, day)!!; assertEquals(18, r.from.hour); assertEquals(21, r.to.hour); assertEquals(17.4, r.rain, 0.01); assertEquals("Until about 21:00, 17 mm in total", text(r, day, "km/h", clock))
        assertEquals("Thunderstorm likely until 19:00", title(s, day.withHour(18), clock))
        val t = storm(f, day.plusDays(1).withHour(5), 60)!!; assertEquals(16, t.from.hour)
        assertEquals("Thunderstorm tomorrow around 16:00", title(t, day.withHour(23), clock))
        assertNull(storm(f, day.withHour(2), 90, 12)); assertNull(storm(load(wet = listOf(Wet(0, 18, 1.0, 95, 40.0, 25))), day, 60))
        val g = storm(load(wet = listOf(Wet(0, 17, 0.0, 3, 72.0, 5))), day, 60)!!; assertEquals("Strong gusts around 17:00", title(g, day, clock)); assertEquals("Gusts up to 20 m/s", text(g, day, "m/s", clock))
        // Eine trockene Stunde dazwischen trennt nicht, zwei schon
        assertEquals(20, rain(load(wet = listOf(Wet(0, 17, 1.0), Wet(0, 19, 1.0))), day)!!.to.hour); assertEquals(18, rain(load(wet = listOf(Wet(0, 17, 1.0), Wet(0, 20, 1.0))), day)!!.to.hour)
        assertTrue("hail possible" in text(storm(f, day.plusDays(7), 60)!!, day.plusDays(7), "km/h", clock))
    }

    @Test fun warnsOnce() {
        val f = load()
        val a = plan(f, day, on, Told(), false); assertEquals(listOf(Kind.STORM), a.now.map { it.kind }); assertEquals(day.withHour(17).withMinute(15), a.again)
        // Eine Stunde später dasselbe Gewitter, dann etwas verschoben, dann viel stärker
        assertTrue(plan(f, day.plusHours(1), on, a.told, false).now.isEmpty())
        val moved = load(day, listOf(Wet(0, 20, 8.0, 95, 80.0))); assertTrue(plan(moved, day, on, a.told, false).now.isEmpty())
        val strong = load(day, listOf(Wet(0, 18, 8.0, 95, 105.0))); assertEquals(1, plan(strong, day, on, a.told, false).now.size)
        // Der Regen gehört zum Gewitter und meldet sich nicht noch einmal
        assertTrue(plan(f, day.withHour(17).withMinute(15), on, a.told, false).now.isEmpty())
        // Am nächsten Tag kommt ein neues
        val next = readForecast(Json.read(Sample.json(day)), ms(day.plusDays(1).withHour(9))); assertEquals(listOf(Kind.STORM), plan(next, day.plusDays(1).withHour(9), on, a.told, false).now.map { it.kind })
    }

    @Test fun rainSoon() {
        val f = load(day, listOf(Wet(0, 17, 1.5), Wet(0, 18, 2.0), Wet(0, 23, 1.0)))
        val a = plan(f, day, on, Told(), false); assertTrue(a.now.isEmpty()); assertEquals(day.withHour(16).withMinute(15), a.again)
        val b = plan(f, a.again!!, on, a.told, false); assertEquals("Rain around 17:00", title(b.now.single(), a.again!!, clock)); assertNull(b.again)
        assertTrue(plan(f, a.again!!.plusMinutes(20), on, b.told, false).now.isEmpty())
        val c = plan(f, day.withHour(18), on, b.told, false); assertTrue(c.now.isEmpty())
        // Später am Abend neuer Regen, aber nachts bleibt es still
        val late = day.withHour(22).withMinute(20); val g = load(late, listOf(Wet(0, 23, 1.0))); val e = plan(g, late, on, c.told, true); assertTrue(e.now.isEmpty()); assertEquals(1, plan(g, late, on, c.told, false).now.size)
        assertTrue(plan(g, late, Settings(), Told(), false).now.isEmpty())
        // Mit einer alten Vorhersage wird nicht gewarnt
        val old = readForecast(Json.read(Sample.json(day, listOf(Wet(0, 23, 1.0)))), ms(day)); assertTrue(plan(old, late, on, Told(), false).now.isEmpty())
    }

    @Test fun nights() {
        val f = load(day.withHour(3), listOf(Wet(0, 14, 9.0, 95, 80.0)))
        assertTrue(plan(f, day.withHour(3), on, Told(), true).now.isEmpty()); assertEquals(1, plan(f, day.withHour(7), on, Told(), false).now.size)
        val soon = load(day.withHour(3), listOf(Wet(0, 5, 9.0, 95, 80.0))); assertEquals(1, plan(soon, day.withHour(3), on, Told(), true).now.size)
        assertTrue(quiet(on, LocalTime.of(23, 0)) && quiet(on, LocalTime.of(5, 59)) && !quiet(on, LocalTime.of(6, 0)) && !quiet(on.copy(quiet = false), LocalTime.of(3, 0)))
        val noon = on.copy(quietFrom = 13, quietTo = 15); assertTrue(quiet(noon, LocalTime.of(14, 0)) && !quiet(noon, LocalTime.of(15, 0)) && !quiet(noon, LocalTime.of(2, 0)))
    }

    @Test fun units() {
        assertEquals("34°", degrees(34.4, false)); assertEquals("93°", degrees(34.0, true)); assertEquals("0°", degrees(-0.3, false)); assertEquals("-3°", degrees(-2.6, false))
        assertEquals("22 m/s", speed(78.0, "m/s")); assertEquals("48 mph", speed(78.0, "mph"))
        assertEquals(listOf("N", "N", "NE", "S", "NW"), listOf(0, 350, 40, 180, 315).map(::compass))
        assertEquals(listOf("low", "moderate", "very high", "extreme"), listOf(2.4, 2.6, 9.0, 11.2).map(::uvText)); assertEquals(listOf("0 mm", "0.4 mm", "12 mm"), listOf(0.0, 0.4, 12.4).map(::mm))
    }

    @Test fun atlas() {
        val f = listOf("src/main/assets/map.bin", "app/src/main/assets/map.bin").map { java.io.File(it) }.first { it.exists() }
        val a = readAtlas(f.readBytes()); assertTrue(a.towns.size > 7000 && a.coast.size > 1000 && a.borders.size > 500 && a.rivers.size > 500)
        val l = a.towns.first { it.name == "Lisbon" }; assertEquals(mapX(-9.14), l.x.toDouble(), 0.0002); assertEquals(mapY(38.72), l.y.toDouble(), 0.0002); assertTrue(a.towns.zipWithNext().all { (x, y) -> x.rank <= y.rank })
        assertTrue((a.coast + a.borders + a.regions + a.rivers).all { it.left >= -0.001 && it.right <= 1.001 && it.top >= 0 && it.bottom <= 1 && it.points.size >= 4 })
    }

    @Test fun map() {
        assertEquals(0.5, mapX(0.0), 1e-9); assertEquals(0.5, mapY(0.0), 1e-9); assertEquals(0.0, mapY(85.0511), 0.002)
        val p = Place("g1", "Lisbon", "", 38.72, -9.13); val k = lookAt(p, 2.5f)
        assertEquals(500f, k.screenX(mapX(p.lon), 1000f), 0.01f)
        val t = k.tiles(1000f, 1700f); assertEquals(6, t.first().z); assertEquals(TileAt(6, 30, 24), t.first()); assertTrue("${t.size}", t.size in 1..9)
        // Der Punkt unter den Fingern bleibt, wo er ist
        val m = k.move(0f, 0f, 2f, 200f, 300f, 1000f, 1700f, 1.0, 1e9); val gx = k.x + (200 - 500) / k.world; assertEquals(200f, m.screenX(gx, 1000f), 0.1f); assertEquals(k.world * 2, m.world, 1e-6)
        assertEquals(k.screenX(0.5, 1000f) + 30, k.move(30f, 0f, 1f, 0f, 0f, 1000f, 1700f, 1.0, 1e9).screenX(0.5, 1000f), 0.1f)
        assertTrue(Look(0.0, 0.02, 4000.0).tiles(1000f, 1700f).all { it.x >= 0 && it.y >= 0 && it.z == 2 })
    }

    @Test fun frames() {
        val f = readFrames(Json.read("""{"version":"2.0","host":"https://tilecache.rainviewer.com","radar":{"past":[{"time":1200,"path":"/v2/radar/b1"},{"time":600,"path":"/v2/radar/a0"},{"time":5,"path":"/../x"},{"path":"/v2/radar/c"}],"nowcast":[]}}"""))
        assertEquals(listOf(600_000L, 1_200_000L), f.list.map { it.time }); assertEquals("https://tilecache.rainviewer.com/v2/radar/a0/512/6/22/36/2/1_1.png", radarUrl(f.host, f.list[0], TileAt(6, 22, 36)))
        listOf("https://evil.example/rainviewer.com", "http://tilecache.rainviewer.com", "https://xrainviewer.com").forEach { h -> assertTrue(h, runCatching { readFrames(Json.read("""{"host":"$h","radar":{"past":[{"time":1,"path":"/v2/radar/a"}]}}""")) }.isFailure) }
        assertTrue(runCatching { readFrames(Json.read("""{"host":"https://tilecache.rainviewer.com","radar":{"past":[]}}""")) }.isFailure)
    }

    @Test fun placesAndBackup() {
        val a = Place("g1", "Lisbon", "Portugal", 38.72, -9.13); val b = Place("g2", "Porto", "Portugal", 41.15, -8.61); val h = Place(HERE, "My location", "", 38.79, -9.20)
        assertEquals(274.0, distance(a, b), 4.0); assertEquals("Near Lisbon", whereabouts(h, listOf(a, b, h))); assertEquals("38.8° N, 9.2° W", whereabouts(h, listOf(b, h)))
        val d = Data(Settings("days", true, "mph", true, 80, true, false, 21, 7, "g2", false), listOf(a, h, b)); assertEquals(d, readData(Json.read(Json.write(d.map()))))
        assertEquals(Data(), readData(Json.read("""{"settings":{"wind":"knots","gusts":7,"quietFrom":99},"places":[{"id":"../x","latitude":1,"longitude":1},{"id":"g1"},7]}""")))
        assertEquals(listOf(a, b), Data(places = listOf(a)).merge(d.copy(places = listOf(a.copy(id = "g9"), h, b))).places); assertEquals(a, d.place("nix"))
    }
}
