package com.personal.rainroute

import com.personal.rainroute.core.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreTest {
    private fun found(text: String) = (LinkParser.parse(text) as ParseResult.Found).location

    private fun assertPoint(lat: Double, lon: Double, p: LatLon, tolerance: Double = 0.0002) {
        assertEquals(lat, p.lat, tolerance)
        assertEquals(lon, p.lon, tolerance)
    }

    @Test fun googlePinBeatsCamera() {
        val r = found("https://www.google.com/maps/place/Mid+Valley/@3.1000,101.6000,17z/data=!3m1!4b1!8m2!3d3.1177!4d101.6774")
        assertPoint(3.1177, 101.6774, r.point)
        assertEquals("Mid Valley", r.label)
        assertEquals(false, r.approximate)
    }

    @Test fun cameraOnlyIsMarkedApproximate() =
        assertTrue(found("https://www.google.com/maps/@3.1578,101.7119,15z").approximate)

    @Test fun whatsAppShareWithName() {
        val r = found("Pavilion KL\nhttps://maps.google.com/?q=3.149000,101.713400")
        assertPoint(3.149, 101.7134, r.point)
        assertEquals("Pavilion KL", r.label)
    }

    @Test fun geoUriPrefersQueryOverZeroOrigin() =
        assertPoint(5.4164, 100.3327, found("geo:0,0?q=5.4164,100.3327(Penang)").point)

    @Test fun encodedCommaAndPlainText() {
        assertPoint(1.4927, 103.7414, found("https://www.google.com/maps/search/?api=1&query=1.4927%2C103.7414").point)
        assertPoint(2.1896, 102.2501, found("2.1896, 102.2501").point)
    }

    @Test fun degreesMinutesSeconds() =
        assertPoint(3.1390, 101.6869, found("3°08'20.4\"N 101°41'12.8\"E").point)

    @Test fun shortLinkNeedsNetworkOnlyForGoogle() {
        assertTrue(LinkParser.parse("https://maps.app.goo.gl/abc123XYZ") is ParseResult.NeedsNetwork)
        assertEquals(ParseResult.NotFound, LinkParser.parse("https://example.com/abc"))
        assertEquals(false, LinkParser.isExpandable("https://google.com.evil.example/x"))
    }

    @Test fun plusCodes() {
        val full = PlusCode.decode("6PM34MQP+HR", LatLon(0.0, 0.0))!!
        val short = PlusCode.decode("4MQP+HR", LatLon(3.1, 101.7))
        assertNotNull(short)
        assertPoint(full.lat, full.lon, short!!, 1e-6)
    }

    @Test fun plusCodeReferenceExample() =
        assertPoint(47.365590, 8.524997, PlusCode.decode("8FVC9G8F+6X", LatLon(0.0, 0.0))!!)

    @Test fun polylineReferenceExample() {
        val line = Geo.decodePolyline("_p~iF~ps|U_ulLnnqC_mqNvxq`@", 5)
        assertEquals(3, line.size)
        assertPoint(43.252, -126.453, line[2])
    }

    private val line = listOf(LatLon(3.0, 101.0), LatLon(3.0, 101.1), LatLon(3.0, 101.2))
    private val route = Route(
        TravelMode.CAR, line,
        listOf(Maneuver("Start", 0), Maneuver("Turn left", 1), Maneuver("Arrive", 2)),
        22200.0, 1800.0,
    )

    @Test fun navigationProgress() {
        val p = NavTracker.progress(route, LatLon(3.0, 101.05))
        assertEquals("Turn left", p.nextInstruction)
        assertEquals(false, p.offRoute)
        assertTrue(p.metersToNext in 5000.0..6000.0)
        assertTrue(NavTracker.progress(route, LatLon(3.01, 101.05)).offRoute)
        assertTrue(NavTracker.progress(route, line.last()).arrived)
    }

    @Test fun routeRequestAndResponse() {
        assertTrue(RouteJson.request(line[0], line[2], "motorcycle", true).contains("use_tolls"))
        assertTrue(!RouteJson.request(line[0], line[2], "bicycle", true).contains("use_tolls"))
        val json = """{"trip":{"legs":[{"shape":"_izlhA~rlgdF_{geC~ywl@","maneuvers":[{"instruction":"Go","begin_shape_index":0}]}],"summary":{"length":1.5,"time":90}}}"""
        val r = RouteJson.parse(json, TravelMode.WALK)
        assertEquals(1500.0, r.distanceMeters, 0.001)
        assertEquals(2, r.shape.size)
    }

    @Test fun rainSamplingAndSummary() {
        val samples = Rain.sample(route, 0.0, 1000)
        assertEquals(0.0, samples.first().alongMeters, 0.1)
        assertEquals(2800.0, samples.last().etaEpochSeconds.toDouble(), 2.0)
        assertTrue(samples.size <= 20)
        val dry = samples.map { RainSample(it, RainLevel.DRY, null) }
        assertEquals("No rain expected along the route", Rain.summary(dry, 1000))
        val wet = dry.mapIndexed { i, s -> if (i == 2) s.copy(radarNow = RainLevel.HEAVY) else s }
        assertTrue(Rain.summary(wet, 1000).startsWith("Heavy rain in about"))
        assertTrue(Rain.summary(wet, 1000).contains("on radar now"))
    }

    @Test fun radarIgnoredForFarArrival() {
        val s = RainSample(RoutePoint(line[0], 0.0, 10_000), RainLevel.HEAVY, null)
        assertEquals(RainLevel.DRY, s.level(0))
    }

    @Test fun forecastParsingHandlesOneOrMany() {
        val one = """{"hourly":{"time":[3600,7200],"precipitation":[0.0,8.0],"precipitation_probability":[0,90],"weather_code":[0,95]}}"""
        assertEquals(1, Rain.parseForecast(one).size)
        val two = Rain.parseForecast("[$one,$one]")
        assertEquals(2, two.size)
        assertEquals(RainLevel.HEAVY, Rain.forecastLevel(Rain.hourFor(two[0], 4000)!!))
        assertNull(Rain.hourFor(two[0], 99_999))
    }

    @Test fun radarColours() {
        assertEquals(RainLevel.DRY, Rain.radarLevel(0))
        assertEquals(RainLevel.LIGHT, Rain.radarLevel(0xFF88DDEE.toInt()))
        assertEquals(RainLevel.MODERATE, Rain.radarLevel(0xFF0077AA.toInt()))
        assertEquals(RainLevel.HEAVY, Rain.radarLevel(0xFFFF4400.toInt()))
    }

    @Test fun warningsFilteredByValidityAndPeninsula() {
        val json = """[
          {"warning_issue":{"title_en":"Thunderstorm"},"valid_to":"2030-01-01T00:00:00","heading_en":"Thunderstorms Warning","text_en":"Selangor and Penang"},
          {"warning_issue":{"title_en":"Old"},"valid_to":"2000-01-01T00:00:00","heading_en":"Old","text_en":"Johor"},
          {"warning_issue":{"title_en":"Sea"},"valid_to":null,"heading_en":"Rough Seas","text_en":"Waters off Sabah"}]"""
        val w = MetMalaysia.parseWarnings(json, 1_800_000_000)
        assertEquals(1, w.size)
        assertEquals(listOf("Pulau Pinang", "Selangor"), w[0].states)
    }

    @Test fun forecastTranslation() {
        assertEquals("Isolated thunderstorms (inland)", MetMalaysia.english("Ribut petir di satu dua tempat di kawasan pedalaman"))
        assertEquals("No rain", MetMalaysia.english("Tiada hujan"))
        assertEquals("Rain", MetMalaysia.english("Hujan"))
    }

    @Test fun railPathWithTransfer() {
        val net = RailNetwork.parse(
            """{"stations":[
              {"id":"a","name":"A","lat":3.00,"lon":101.00},{"id":"b","name":"B","lat":3.00,"lon":101.02},
              {"id":"c","name":"C","lat":3.0005,"lon":101.02},{"id":"d","name":"D","lat":3.02,"lon":101.02}],
             "edges":[{"from":"a","to":"b","seconds":120,"line":"Red"},{"from":"c","to":"d","seconds":120,"line":"Blue"}]}""",
        )
        val path = net.path("a", "d")!!
        assertEquals(listOf("Red", "Blue"), path.rides.map { it.line })
        assertEquals("A", path.board.name)
        assertEquals("D", path.alight.name)
        assertTrue(path.seconds > 840)
        assertNull(net.path("d", "a"))
    }

    @Test fun railPathFollowsTrackShape() {
        val net = RailNetwork.parse(
            """{"stations":[
              {"id":"a","name":"A","lat":3.00,"lon":101.00},{"id":"b","name":"B","lat":3.00,"lon":101.02},
              {"id":"c","name":"C","lat":3.02,"lon":101.02}],
             "edges":[{"from":"a","to":"b","seconds":120,"line":"Red","shape":[[3.0,101.0],[3.01,101.01],[3.0,101.02]]},
                      {"from":"b","to":"c","seconds":120,"line":"Red"}]}""",
        )
        val ride = net.path("a", "c")!!.rides.single()
        assertEquals(listOf(3.0, 3.01, 3.0, 3.02), ride.shape.map { it.lat })
        assertEquals(3, ride.stations.size)
    }

    @Test fun compassMaths() {
        assertEquals(90.0, Geo.bearing(LatLon(3.0, 101.0), LatLon(3.0, 101.1)), 0.1)
        assertEquals("N", Geo.cardinal(359.0))
        assertEquals("NW", Geo.cardinal(-45.0))
        assertEquals(0.0, Geo.blendAngle(350.0, 10.0, 0.5), 1e-9)
    }

    @Test fun offlineSearchRanksNameThenDistance() {
        val lines = sequenceOf(
            "Sunway Pyramid\tmall\t3.0733\t101.6067\t",
            "Pyramid Cafe\tcafe\t3.1390\t101.6869\t",
            "Pusat Beli Belah\tmall\t3.2\t101.7\tPyramid Annex",
            "broken line pyramid",
        )
        val hits = PlaceSearch.searchIndex(lines, "pyramid", LatLon(3.139, 101.6869))
        assertEquals(listOf("Pyramid Cafe", "Sunway Pyramid", "Pusat Beli Belah"), hits.map { it.name })
        assertTrue(PlaceSearch.searchIndex(sequenceOf("Ab\tcafe\t3.0\t101.0"), "ab", LatLon(3.0, 101.0)).isEmpty())
        assertEquals("Sunway Pyramid", PlaceSearch.searchIndex(sequenceOf("Sunway Pyramid\tmall\t3.07\t101.6\t"), "pyramid mall", LatLon(3.0, 101.0)).single().name)
    }

    @Test fun offlineSearchFindsAddresses() {
        val lines = sequenceOf(
            "Cafe X\tcafe\t3.15\t101.71\t\t12 Jalan Ampang, Kuala Lumpur",
            "Old index line\tshop\t3.1\t101.6\t",
            "Jalan Ampang\troad\t3.16\t101.72\t\t",
        )
        val hits = PlaceSearch.searchIndex(lines, "12 ampang", LatLon(3.15, 101.71))
        assertEquals(listOf("Cafe X"), hits.map { it.name })
        assertEquals("12 Jalan Ampang, Kuala Lumpur", hits.single().address)
        // A name match still ranks above an address-only match.
        assertEquals(listOf("Jalan Ampang", "Cafe X"), PlaceSearch.searchIndex(lines, "ampang", LatLon(3.15, 101.71)).map { it.name })
        assertEquals("", PlaceSearch.searchIndex(lines, "old index", LatLon(3.0, 101.0)).single().address)
    }

    @Test fun onlineSearchParsing() {
        val json = """{"features":[{"geometry":{"coordinates":[101.6067,3.0733]},"properties":{"name":"Sunway Pyramid","city":"Subang Jaya","state":"Selangor"}}]}"""
        val hit = PlaceSearch.parseOnline(json).single()
        assertEquals("Subang Jaya, Selangor", hit.address)
        val full = PlaceSearch.parseOnline("""{"features":[{"geometry":{"coordinates":[101.6,3.1]},"properties":{"name":"Cafe X","osm_value":"cafe","housenumber":"12","street":"Jalan Ampang","postcode":"50450","city":"Kuala Lumpur"}}]}""").single()
        assertEquals("cafe", full.detail)
        assertEquals("12 Jalan Ampang, Kuala Lumpur, 50450", full.address)
        assertPoint(3.0733, 101.6067, hit.point)
        assertEquals("Subang Jaya", PlaceSearch.parseAreaName(json))
        assertTrue(PlaceSearch.onlineUrl("mid valley", LatLon(3.1, 101.6)).contains("q=mid+valley"))
    }

    @Test fun weatherOverviewParsing() {
        val now = 1_796_500_000L
        val json = """{"current":{"temperature_2m":27.6,"apparent_temperature":32.4,"relative_humidity_2m":81,"precipitation":0.2,"weather_code":95,"wind_speed_10m":5.5,"is_day":0},
          "hourly":{"time":[${now - 7200},$now,${now + 3600}],"temperature_2m":[26,27,28],"precipitation_probability":[1,null,70],"weather_code":[0,1,61]},
          "daily":{"time":[${now - 200000},$now,${now + 86400}],"temperature_2m_min":[20,24,25],"temperature_2m_max":[30,32,33],"precipitation_probability_max":[1,80,60],"weather_code":[0,95,3]}}"""
        val o = WeatherText.parse(json, now)
        assertEquals(28, o.current.temperature)
        assertEquals(2, o.hours.size)
        assertEquals(2, o.days.size)
        assertEquals("Today", WeatherText.day(o.days[0].time, now))
        assertEquals("Thunderstorm", WeatherText.label(o.current.code))
    }

    @Test fun richWeatherAndAirQuality() {
        val now = 1_796_500_000L
        val json = """{"current":{"temperature_2m":27.6,"apparent_temperature":32.4,"relative_humidity_2m":81,"precipitation":0.2,"weather_code":3,"wind_speed_10m":5.5,"wind_direction_10m":225,"wind_gusts_10m":18.2,"pressure_msl":1009.6,"cloud_cover":88,"is_day":1},
          "hourly":{"time":[$now,${now + 3600}],"temperature_2m":[27,28],"precipitation_probability":[10,70],"precipitation":[0.0,1.5],"weather_code":[3,61],"wind_speed_10m":[6.4,9.0],"visibility":[24140.0,10000.0],"uv_index":[7.3,5.0]},
          "daily":{"time":[$now],"temperature_2m_min":[24],"temperature_2m_max":[33],"precipitation_probability_max":[80],"precipitation_sum":[12.5],"uv_index_max":[11.2],"sunrise":[${now - 3000}],"sunset":[${now + 40000}],"weather_code":[95]}}"""
        val air = """{"current":{"us_aqi":112,"pm2_5":41.3,"pm10":55.0,"ozone":60.0,"nitrogen_dioxide":14.0,"sulphur_dioxide":6.0,"carbon_monoxide":250.0}}"""
        val o = WeatherText.parse(json, now, air)
        assertEquals(225, o.current.windFrom)
        assertEquals(18, o.current.gustKmh)
        assertEquals(1010, o.current.pressureHpa)
        assertEquals(88, o.current.cloudPercent)
        assertEquals(24.14, o.current.visibilityKm!!, 1e-9)
        assertEquals(7.3, o.current.uvIndex!!, 1e-9)
        assertEquals(1.5, o.hours[1].rainMm!!, 1e-9)
        assertEquals(12.5, o.days[0].rainMm!!, 1e-9)
        assertEquals(now - 3000, o.days[0].sunrise)
        assertEquals("Unhealthy for sensitive groups", o.air!!.label)
        assertEquals("Very high", WeatherText.uvLabel(8.0))
        assertNull(WeatherText.parseAir("""{"current":{"us_aqi":null}}"""))
        assertNull(WeatherText.parse(json, now).air)
        assertTrue(WeatherText.airUrl(LatLon(3.1, 101.6)).contains("us_aqi"))
    }

    @Test fun heatIndexMoonAndWarningKinds() {
        val hi = Heat.index(35.0, 60)!!
        assertTrue(hi in 43.0..47.0)
        assertEquals("Danger", Heat.label(hi))
        assertNull(Heat.index(25.0, 80))
        val newMoon = Moon.at(java.time.Instant.parse("2024-01-11T11:57:00Z").epochSecond)
        val fullMoon = Moon.at(java.time.Instant.parse("2024-01-25T17:54:00Z").epochSecond)
        assertTrue(newMoon.illumination < 0.03)
        assertEquals("New moon", newMoon.name)
        assertTrue(fullMoon.illumination > 0.97)
        assertEquals("Full moon", fullMoon.name)
        assertEquals(WarningKind.FLOOD, Warning("Flood Warning", "Heavy rain", null, null).kind)
        assertEquals(WarningKind.HEAT, Warning("Hot Weather Warning", "", null, null).kind)
        assertEquals(WarningKind.RAIN, Warning("Amaran Hujan Lebat", "", null, null).kind)
        assertEquals(WarningKind.SEA, Warning("Strong winds and rough seas", "", null, null).kind)
        assertEquals(WarningKind.OTHER, Warning("Notice", "nothing", null, null).kind)
    }

    @Test fun rainSoonAndWeatherAlongRoute() {
        val now = 1_796_500_000L
        fun o(rainNow: Double, vararg hours: HourWeather) = Overview(
            CurrentWeather(27, 30, 80, 5, rainNow, 3, true), hours.toList(), emptyList(),
        )
        val dry = HourWeather(now + 3600, 27, 10, 3, 5, 0.0)
        val wet = HourWeather(now + 7200, 26, 80, 63, 8, 3.0)
        assertTrue(WeatherText.rainSoon(o(0.0, dry, wet), now).startsWith("Moderate rain likely around"))
        assertEquals("No rain expected in the next 3 hours.", WeatherText.rainSoon(o(0.0, dry), now))
        assertTrue(WeatherText.rainSoon(o(1.0, wet, dry.copy(time = now + 9000)), now).startsWith("Raining now. Looks like it eases around"))

        val json = """{"hourly":{"time":[$now],"precipitation":[0.0],"precipitation_probability":[10],"weather_code":[1],"temperature_2m":[29.4],"wind_speed_10m":[12.2]}}"""
        val h = Rain.parseForecast(json).single().single()
        assertEquals(29.4, h.temperature!!, 1e-9)
        val samples = listOf(0.0, 4000.0, 9000.0).mapIndexed { i, along ->
            RainSample(RoutePoint(LatLon(3.0, 101.0 + i * 0.01), along, now + i * 600L), null, h.copy(temperature = 28.0 + i * 2, windKmh = 10.0 + i * 5))
        }
        val lines = Rain.alongRoute(samples, now)
        assertEquals(listOf(0, 4, 9), lines.map { it.km })
        assertEquals("28–32°, wind up to 20 km/h", Rain.conditions(lines))
        assertNull(Rain.conditions(Rain.alongRoute(listOf(RainSample(samples[0].at, null, null)), now)))
    }

    private fun encode(points: List<LatLon>): String {
        val out = StringBuilder()
        var pLat = 0L
        var pLon = 0L
        fun put(v: Long) {
            var n = if (v < 0) (v shl 1).inv() else v shl 1
            while (n >= 0x20) { out.append(((0x20 or (n and 0x1f).toInt()) + 63).toChar()); n = n shr 5 }
            out.append((n.toInt() + 63).toChar())
        }
        points.forEach {
            val lat = Math.round(it.lat * 1e6)
            val lon = Math.round(it.lon * 1e6)
            put(lat - pLat); put(lon - pLon)
            pLat = lat; pLon = lon
        }
        return out.toString()
    }

    @Test fun routeRequestsAndAlternates() {
        val a = LatLon(3.14, 101.69)
        val b = LatLon(3.16, 101.71)
        val req = org.json.JSONObject(RouteJson.request(listOf(a, b), "auto", avoidTolls = true, preferMainRoads = true, alternates = 3))
        assertEquals(3, req.getInt("alternates"))
        val options = req.getJSONObject("costing_options").getJSONObject("auto")
        assertEquals(0, options.getInt("use_tolls"))
        assertEquals(0, options.getInt("use_living_streets"))
        assertTrue(options.getInt("service_penalty") > 15)
        // stops mean no alternates; walking gets no main-road options
        assertFalse(org.json.JSONObject(RouteJson.request(listOf(a, b, a), "auto", false, true, 3)).has("alternates"))
        assertFalse(org.json.JSONObject(RouteJson.request(listOf(a, b), "pedestrian", false, true, 0)).has("costing_options"))

        fun trip(length: Double, time: Double, mid: LatLon) = """{"legs":[{"shape":"${encode(listOf(a, mid, b))}","maneuvers":[{"instruction":"Go","begin_shape_index":0}]}],
            "summary":{"length":$length,"time":$time}}"""
        val json = """{"trip":${trip(4.0, 600.0, LatLon(3.15, 101.69))},"alternates":[{"trip":${trip(4.5, 660.0, LatLon(3.14, 101.71))}},{"nope":1}]}"""
        val routes = RouteJson.parseAll(json, TravelMode.CAR)
        assertEquals(2, routes.size)
        assertEquals(4000.0, routes[0].distanceMeters, 1e-6)
        assertEquals(660.0, routes[1].durationSeconds, 1e-6)
        assertEquals(3, routes[1].shape.size)
        assertEquals(1, RouteJson.parseAll("""{"trip":${trip(1.0, 60.0, a)}}""", TravelMode.CAR).size)
    }

    @Test fun widgetGraphSeries() {
        val midnight = Days.startOf(0L)
        val hours = (0 until 48).map { HourWeather(midnight + it * 3600L, 25 + it % 5, it * 2, 1, windKmh = 8, feelsLike = 28, gustKmh = 14) }
        val o = Overview(CurrentWeather(27, 30, 80, 5, 0.0, 3, true), hours.take(24), emptyList(), allHours = hours)
        val temp = WidgetGraphs.series(WidgetGraph.TEMPERATURE, o, 0L) { "h$it" }!!
        assertEquals(24, temp.values.size) // today only, midnight to midnight
        assertEquals(28.0, temp.second!![0]!!, 1e-9)
        assertEquals(100.0, WidgetGraphs.series(WidgetGraph.RAIN, o, 0L)!!.max!!, 1e-9)
        assertEquals(14.0, WidgetGraphs.series(WidgetGraph.WIND, o, 0L)!!.second!![3]!!, 1e-9)
        assertEquals(24, WidgetGraphs.series(WidgetGraph.RAIN, o, 86_400L)!!.values.size) // tomorrow's hours exist too
        assertNull(WidgetGraphs.series(WidgetGraph.NONE, o, 0L))
        assertNull(WidgetGraphs.series(WidgetGraph.AIR, o, 0L))
        assertNull(WidgetGraphs.series(WidgetGraph.UV, o, 0L))
        assertEquals(WeatherText.SkyKind.CLOUDY, WeatherText.sky(75))
    }

    @Test fun dayTabs() {
        val now = 1_796_600_000L // an afternoon in Malaysia
        val today = Days.startOf(now)
        // Yesterday, today and the next two days have data; the third day ahead has none.
        val hours = (-1..2).flatMap { d -> (0 until 24).map { HourWeather(today + d * Days.DAY + it * 3600L, 27, 10, 1) } }
        val tabs = Days.tabs(hours, now)
        assertEquals(listOf("Yesterday", "Today", "Tomorrow"), tabs.take(3).map { it.label })
        assertEquals(4, tabs.size)
        val expected = java.time.Instant.ofEpochSecond(today + 2 * Days.DAY).atOffset(java.time.ZoneOffset.ofHours(8)).dayOfWeek
            .getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.US)
        assertEquals(expected, tabs[3].label)
        assertEquals(24, Days.hoursOn(hours, tabs[1].start).size)
        assertEquals(today, tabs[1].start)
        assertEquals(16 * 3600L, today % Days.DAY) // Malaysian midnight is 16:00 UTC the day before
    }

    @Test fun airQualityByDay() {
        val json = """{"current":{"us_aqi":80,"pm2_5":10.0},"hourly":{"time":[0,3600,7200],"us_aqi":[100,120,140],"pm2_5":[10.0,20.0,30.0],"pm10":[1.0,null,3.0]}}"""
        val air = WeatherText.parseAir(json, 0L)!!
        assertEquals(3, air.all.size)
        assertEquals(20.0, air.all[1].pm25!!, 1e-9)
        val day = AirQuality.forDay(air.all)!!
        assertEquals(120, day.aqi)
        assertEquals(20.0, day.pm25, 1e-9)
        assertEquals(2.0, day.pm10, 1e-9) // missing hours are skipped
        assertTrue(day.hasPollutants)
        // Saved data from before pollutants were requested hourly: the index only.
        val old = AirQuality.forDay(listOf(HourAqi(0, 90), HourAqi(3600, 110)))!!
        assertEquals(100, old.aqi)
        assertFalse(old.hasPollutants)
        assertNull(AirQuality.forDay(emptyList()))
    }

    @Test fun dayEndsAtNextMidnight() {
        val start = Days.startOf(0L)
        val hours = (0 until 48).map { HourWeather(start + it * 3600L, 25, 10, 1) }
        assertEquals(25, Days.hoursWithEnd(hours, start).size)
        assertEquals(start + Days.DAY, Days.hoursWithEnd(hours, start).last().time)
        assertEquals(24, Days.hoursWithEnd(hours.take(24), start).size) // no next midnight in the data
        // Tabs follow the data a page actually has.
        val tabs = Days.tabsFor(listOf(start + 3600L, start + Days.DAY + 3600L), 0L)
        assertEquals(listOf("Today", "Tomorrow"), tabs.map { it.label })
    }

    @Test fun rainChanceAlertsOncePerRise() {
        assertEquals(true to true, RainChance.decide(60, 50, false))
        assertEquals(false to true, RainChance.decide(80, 50, true)) // still high: stay quiet
        assertEquals(false to false, RainChance.decide(30, 50, true)) // dropped: rearm
        assertEquals(true to true, RainChance.decide(50, 50, false)) // the limit itself counts
        val hours = listOf(
            HourWeather(1_000L, 25, 20, 1), HourWeather(4_600L, 25, 70, 1), HourWeather(8_200L, 25, 55, 1), HourWeather(60_000L, 25, 95, 1),
        )
        val o = Overview(CurrentWeather(27, 30, 80, 5, 0.0, 3, true), hours, emptyList())
        assertEquals(70, RainChance.peak(o, 1_000L)!!.rainChance) // only the next 3 hours count
        assertNull(RainChance.peak(Overview(o.current, emptyList(), emptyList()), 0L))
    }

    @Test fun hazeAlertsOncePerRise() {
        assertFalse(Haze.shouldAlert(1, 0))
        assertTrue(Haze.shouldAlert(2, 0))
        assertFalse(Haze.shouldAlert(2, Haze.nextRemembered(2)))
        assertTrue(Haze.shouldAlert(3, Haze.nextRemembered(2)))
        assertFalse(Haze.shouldAlert(2, Haze.nextRemembered(3)))
        assertTrue(Haze.shouldAlert(2, Haze.nextRemembered(1)))
    }

    @Test fun detailHelpers() {
        assertEquals(WeatherText.SkyKind.CLEAR, WeatherText.sky(1))
        assertEquals(WeatherText.SkyKind.RAIN, WeatherText.sky(81))
        assertEquals(WeatherText.SkyKind.STORM, WeatherText.sky(95))
        assertEquals(WeatherText.SkyKind.FOG, WeatherText.sky(45))
        assertEquals("Gentle breeze", WeatherText.beaufort(15.0))
        assertEquals("12 h 07 min", WeatherText.duration(12 * 3600 + 7 * 60L))
        assertEquals("Poor, hazy", WeatherText.visibilityLabel(2.0))
        assertEquals("Very humid", WeatherText.humidityLabel(90))
        fun hours(vararg p: Int) = p.mapIndexed { i, v -> HourWeather(i * 3600L, 27, 0, 1, pressureHpa = v) }
        assertEquals("Falling", WeatherText.pressureTrend(hours(1010, 1010, 1009, 1009, 1008, 1008, 1007)))
        assertEquals("Rising", WeatherText.pressureTrend(hours(1008, 1008, 1009, 1009, 1010, 1010, 1011)))
        assertEquals("Steady", WeatherText.pressureTrend(hours(1010, 1010, 1010)))
        assertEquals(0.5, Sun.progress(100, 300, 200)!!, 1e-9)
        assertNull(Sun.progress(100, 300, 400))
        val from = java.time.Instant.parse("2024-01-12T00:00:00Z").epochSecond
        val full = Moon.next(from, true)!!
        val new = Moon.next(from, false)!!
        assertTrue(Math.abs(full - java.time.Instant.parse("2024-01-25T17:54:00Z").epochSecond) < 24 * 3600)
        assertTrue(Math.abs(new - java.time.Instant.parse("2024-02-09T22:59:00Z").epochSecond) < 24 * 3600)
    }

    @Test fun hourlyDetailsAndAirForecast() {
        val now = 1_796_500_000L
        val t = listOf(now, now + 3600)
        fun arr(a: Number, b: Number) = "[$a,$b]"
        val json = """{"current":{"temperature_2m":27,"apparent_temperature":30,"weather_code":1},
          "hourly":{"time":$t,"temperature_2m":${arr(27,28)},"precipitation_probability":${arr(0,0)},"weather_code":${arr(1,1)},
            "relative_humidity_2m":${arr(80,75)},"apparent_temperature":${arr(31,32)},"pressure_msl":${arr(1010,1009)},"cloud_cover":${arr(40,50)},
            "wind_gusts_10m":${arr(20,25)},"wind_direction_10m":${arr(90,100)},"visibility":${arr(20000,8000)},"uv_index":${arr(5,6)}},
          "daily":{"time":[$now],"temperature_2m_min":[24],"temperature_2m_max":[33],"precipitation_probability_max":[10],"weather_code":[1]}}"""
        val air = """{"current":{"us_aqi":60,"pm2_5":10.0},"hourly":{"time":[${now - 7200},$now,${now + 3600}],"us_aqi":[40,60,null]}}"""
        val o = WeatherText.parse(json, now, air)
        val h = o.hours[1]
        assertEquals(32, h.feelsLike)
        assertEquals(75, h.humidity)
        assertEquals(1009, h.pressureHpa)
        assertEquals(50, h.cloudPercent)
        assertEquals(8.0, h.visibilityKm!!, 1e-9)
        assertEquals(6.0, h.uvIndex!!, 1e-9)
        assertEquals(25, h.gustKmh)
        assertEquals(100, h.windFrom)
        assertEquals(listOf(60), o.air!!.hourly.map { it.aqi })
        assertTrue(WeatherText.airUrl(LatLon(3.1, 101.6)).contains("hourly=us_aqi"))
    }

    @Test fun rainHistoryIsKept() {
        val now = 1_796_500_000L
        val times = (-30..2).map { now + it * 3600L }
        val json = """{"current":{"temperature_2m":27,"apparent_temperature":30,"weather_code":1},
          "hourly":{"time":${times},"temperature_2m":${times.map { 27 }},"precipitation_probability":${times.map { 0 }},"weather_code":${times.map { 1 }},"precipitation":${times.map { 0.5 }}},
          "daily":{"time":[$now],"temperature_2m_min":[24],"temperature_2m_max":[33],"precipitation_probability_max":[10],"weather_code":[1]}}"""
        val o = WeatherText.parse(json, now)
        assertEquals(24, o.history.size)
        assertEquals(12.0, o.history.sumOf { it.millimeters }, 1e-9)
        assertTrue(WeatherText.url(LatLon(3.1, 101.6)).contains("past_days=1"))
    }

    @Test fun shareLinksCanBeReadBack() {
        val p = LatLon(3.1177, 101.6774)
        assertPoint(p.lat, p.lon, found(ShareLinks.googleMaps(p)).point)
        val osm = found(ShareLinks.openStreetMap(p))
        assertPoint(p.lat, p.lon, osm.point)
        assertEquals(false, osm.approximate)
        assertPoint(p.lat, p.lon, found(ShareLinks.plain(p)).point)
        assertTrue(found("https://www.openstreetmap.org/#map=15/3.1500/101.7100").approximate)
    }

    @Test fun scaleBarMaths() {
        assertEquals(500.0, Geo.scaleStep(730.0), 1e-9)
        assertEquals(2000.0, Geo.scaleStep(2999.0), 1e-9)
        assertEquals(1.0, Geo.scaleStep(1.5), 1e-9)
        assertEquals("2 km", Geo.scaleLabel(2000.0))
        assertEquals("500 m", Geo.scaleLabel(500.0))
        assertEquals("1.25 km", Geo.scaleLabel(1250.0))
        assertEquals("250 m", Geo.scaleLabel(250.0))
        assertEquals("0.5 m", Geo.scaleLabel(0.5))
        assertEquals("0 m", Geo.scaleLabel(0.0))
        // Zoom 0 spans the world in 512 dp, so one dp is about 78 km at the equator.
        assertEquals(78271.5, Geo.metersPerDp(0.0, 0.0), 1.0)
        assertTrue(Geo.metersPerDp(3.0, 15.0) < Geo.metersPerDp(3.0, 14.0))
    }

    @Test fun turnAngle() {
        assertEquals(40.0, Geo.turn(350.0, 30.0), 1e-9)
        assertEquals(-90.0, Geo.turn(90.0, 0.0), 1e-9)
    }

    @Test fun routeSlicing() {
        val cum = route.cumulative
        val part = Geo.slice(route.shape, cum, cum[1] / 2, cum[1] + 1000)
        assertEquals(3, part.size)
        assertEquals(101.05, part.first().lon, 1e-4)
        assertEquals(2, Geo.slice(route.shape, cum, 0.0, cum[1] / 2).size)
    }

    @Test fun rainColouredRoute() {
        val total = route.cumulative.last()
        val samples = listOf(0.0, total / 2, total).map { along ->
            val pt = RoutePoint(Geo.pointAt(route.shape, route.cumulative, along), along, 1000)
            RainSample(pt, if (along == total / 2) RainLevel.HEAVY else RainLevel.DRY, null)
        }
        val pieces = Rain.colourSegments(route, samples, 1000)
        assertEquals(listOf(RainLevel.HEAVY, RainLevel.HEAVY), pieces.map { it.level })
        assertEquals(1, Rain.colourSegments(route, emptyList(), 0).size)
        val dry = Rain.colourSegments(route, samples.map { it.copy(radarNow = RainLevel.DRY) }, 1000)
        assertTrue(dry.all { it.level == RainLevel.DRY })
    }

    @Test fun multiStopRequest() {
        val json = RouteJson.request(listOf(line[0], line[1], line[2]), "auto", false)
        assertEquals(3, org.json.JSONObject(json).getJSONArray("locations").length())
    }

    @Test fun warningKeysAndStates() {
        val a = Warning("Thunderstorms", "Selangor", null, 5)
        assertEquals(a.key, a.copy().key)
        assertTrue(a.key != a.copy(text = "Johor").key)
        assertEquals(1, MetMalaysia.relevant(listOf(a, a.copy(text = "Johor")), setOf("Selangor")).size)
    }

    @Test fun placesRoundTripAndSearch() {
        val list = listOf(Place("1", "Mid Valley", "Mall", LatLon(3.1177, 101.6774)), Place("2", "Home", "Home", LatLon(3.0, 101.0)))
        assertEquals(list, Places.decode(Places.encode(list)))
        assertEquals("1", Places.search(list, "mall", null).single().id)
    }

    @Test fun widgetPayloadRoundTrip() {
        val hours = (0 until 30).map { HourWeather(1_700_000_000L + it * 3600L, 25 + it % 5, it * 3, if (it % 2 == 0) 3 else 61, windKmh = 10, uvIndex = 2.5) }
        val o = Overview(
            CurrentWeather(27, 30, 80, 5, 0.0, 3, true, windFrom = 90, gustKmh = 12, pressureHpa = 1008, cloudPercent = 60, visibilityKm = 9.5, uvIndex = 4.0),
            hours.take(24), listOf(DayWeather(1_700_000_000L, 24, 32, 70, 61)), allHours = hours,
        )
        val json = org.json.JSONObject(WidgetPayload.build("Shah Alam", 1_700_000_100L, false, o, "Heavy rain", 1_700_000_200L))
        assertEquals(WidgetPayload.VERSION, json.getInt("v"))
        assertEquals("Shah Alam", json.getString("area"))
        assertEquals("Heavy rain", json.getString("warning"))
        assertEquals(30, json.getJSONArray("hours").length())
        assertEquals(1, json.getJSONArray("days").length())
        assertEquals("E", json.getJSONObject("current").getString("windDir"))
        assertEquals(1008, json.getJSONObject("current").getInt("pressure"))
        assertFalse(json.has("air"))
        val bare = org.json.JSONObject(WidgetPayload.build("X", 1L, true, Overview(o.current, emptyList(), emptyList()), null, 5L))
        assertFalse(bare.has("warning"))
        assertEquals(0, bare.getJSONArray("hours").length())
    }

    @Test fun hourSchedule() {
        assertEquals(3_600_000L, HourSchedule.nextHour(0L))
        assertEquals(3_600_000L, HourSchedule.nextHour(3_599_999L))
        assertEquals(7_200_000L, HourSchedule.nextHour(3_600_000L)) // exactly on the hour: wait for the next one
        assertEquals(1_000L + 180_000L, HourSchedule.afterBoot(1_000L))
    }

    @Test fun gpxRoundTripAndForeignFiles() {
        val pts = listOf(
            TrackPoint(3.1, 101.6, 30.5, 1_700_000_000_000L),
            TrackPoint(3.101, 101.601, 32.0, 1_700_000_010_000L),
            TrackPoint(3.102, 101.602),
        )
        val back = Gpx.parse(Gpx.write("Ride & <fun>", pts)).tracks.single()
        assertEquals("Ride & <fun>", back.name)
        assertEquals(3, back.points.size)
        assertEquals(30.5, back.points[0].ele!!, 0.01)
        assertEquals(1_700_000_010_000L, back.points[1].timeMs)
        assertNull(back.points[2].ele)
        // A route comes back as a track, and waypoints stay separate.
        val foreign = """<?xml version="1.0"?><gpx><!-- <trkpt lat="1" lon="1"/> -->
            <wpt lat="3.5" lon="101.5"><name>Cafe</name><desc>Good tea</desc></wpt>
            <rte><name>Plan</name><rtept lat='3.1' lon='101.6'/><rtept lon='101.7' lat='3.2'/></rte>
            <trk><trkseg><trkpt lat="3.1" lon="101.6"/><trkpt lat="999" lon="1"/><trkpt lat="3.2" lon="101.7"/></trkseg></trk></gpx>"""
        val file = Gpx.parse(foreign)
        assertEquals(2, file.tracks.size)
        assertEquals("Plan", file.tracks[1].name)
        assertEquals(2, file.tracks[0].points.size) // the invalid point is dropped
        assertEquals("Cafe", file.waypoints.single().name)
        assertEquals("Good tea", file.waypoints.single().note)
        assertEquals(0, Gpx.parse("not xml at all").tracks.size)
    }

    @Test fun trackStatsAndClimb() {
        // 10 fixes, 10 s apart, moving east at about 36 km/h, then a long stop.
        val moving = (0..9).map { TrackPoint(3.0, 101.0 + it * 0.0009, 10.0 + it, 1_000_000L + it * 10_000L) }
        val stopped = TrackPoint(3.0, 101.0 + 9 * 0.0009, 19.0, 1_000_000L + 9 * 10_000L + 600_000L)
        val st = TrackMath.stats(moving + stopped)
        assertEquals(690L, st.elapsedSeconds)
        assertEquals(90L, st.movingSeconds)
        assertTrue(st.averageKmh!! in 30.0..40.0)
        // Noise under the threshold is not climbing; a real hill is.
        assertEquals(0.0, TrackMath.climb(listOf(10.0, 11.0, 10.0, 11.5, 10.0)).first, 0.01)
        val hill = TrackMath.climb(listOf(0.0, 5.0, 10.0, 6.0, 2.0))
        assertEquals(10.0, hill.first, 0.01)
        assertEquals(8.0, hill.second, 0.01)
    }

    @Test fun elevationPlumbing() {
        val shape = listOf(LatLon(3.0, 101.0), LatLon(3.0, 101.4)) // about 45 km
        val sampled = Elevation.sample(shape)
        assertEquals(Elevation.MAX_POINTS, sampled.size)
        assertEquals(0.0, sampled.first().second, 0.01)
        assertEquals(Geo.cumulative(shape).last(), sampled.last().second, 1.0)
        assertEquals(listOf(12.0, 15.5, 0.0), Elevation.parse("""{"elevation":[12,15.5,0]}"""))
        assertTrue(Elevation.url(listOf(LatLon(3.1, 101.6), LatLon(3.2, 101.7))).endsWith("latitude=3.10000,3.20000&longitude=101.60000,101.70000"))
        val flat = (0..9).map { TrackPoint(3.0, 101.0 + it * 0.001, null, null) }
        assertNull(Elevation.fromTrack(flat))
        val hilly = (0..9).map { TrackPoint(3.0, 101.0 + it * 0.001, it * 5.0, null) }
        assertTrue(Elevation.fromTrack(hilly)!!.ascent > 25.0)
    }

    @Test fun leaveLaterPicksTheDrierHour() {
        val base = 1_700_000_000L
        val route = Route(
            TravelMode.CAR, listOf(LatLon(3.0, 101.0), LatLon(3.0, 101.3)), emptyList(), 33_000.0, 2400.0,
        )
        val points = Rain.sample(route, 0.0, base)
        // It rains in the first hour only: leaving an hour later misses it.
        fun hours(pointIndex: Int) = (0..6).map { h ->
            HourForecast(base + (h + 1) * 3600L, if (h == 0) 5.0 else 0.0, if (h == 0) 90 else 0, if (h == 0) 63 else 0)
        }
        val forecasts = points.indices.map(::hours)
        val options = Departure.options(points, forecasts)
        assertEquals(RainLevel.HEAVY.coerceAtMost(options[0].worst), options[0].worst)
        assertTrue(options[0].wetKm > 0)
        val best = Departure.best(options)!!
        assertTrue(best.offsetMinutes >= 30)
        assertEquals(0.0, best.score, 0.001)
        assertEquals("+1 h 30 min", DepartureOption(90, RainLevel.DRY, 0.0, 0.0).label)
        assertEquals(0, Departure.best(listOf(DepartureOption(0, RainLevel.DRY, 0.0, 0.0), DepartureOption(30, RainLevel.DRY, 0.0, 0.0)))!!.offsetMinutes)
    }

    @Test fun radarSetParsing() {
        val json = """{"host":"https://tilecache.rainviewer.com","radar":{
            "past":[{"time":1000,"path":"/v2/radar/a"},{"time":1600,"path":"/v2/radar/b"}],
            "nowcast":[{"time":2200,"path":"/v2/radar/c"}]}}"""
        val set = RadarSet.parse(json)!!
        assertEquals(3, set.images.size)
        assertEquals(1, set.latest)
        assertEquals("https://tilecache.rainviewer.com/v2/radar/b/256/{z}/{x}/{y}/2/1_0.png", set.template(1))
        assertEquals("Now", set.label(1, 1650))
        assertEquals("10 min ago", set.label(0, 1600))
        assertEquals("in 10 min (forecast)", set.label(2, 1600))
        assertNull(RadarSet.parse("""{"host":"x","radar":{"past":[]}}"""))
        // No nowcast is fine.
        assertEquals(1, RadarSet.parse("""{"host":"h","radar":{"past":[{"time":5,"path":"/p"}]}}""")!!.images.size)
    }

    @Test fun speedLimitsFromOverpass() {
        assertEquals(60, SpeedLimit.parseMaxspeed("60"))
        assertEquals(50, SpeedLimit.parseMaxspeed(" 50 km/h"))
        assertEquals(64, SpeedLimit.parseMaxspeed("40 mph"))
        assertNull(SpeedLimit.parseMaxspeed("MY:urban"))
        assertNull(SpeedLimit.parseMaxspeed("none"))
        val json = """{"elements":[
          {"type":"way","tags":{"highway":"primary","maxspeed":"90"},"geometry":[{"lat":3.0,"lon":101.0},{"lat":3.0,"lon":101.01}]},
          {"type":"way","tags":{"highway":"residential","maxspeed":"30"},"geometry":[{"lat":3.0003,"lon":101.0},{"lat":3.0003,"lon":101.01}]},
          {"type":"way","tags":{"highway":"service","maxspeed":"signals"},"geometry":[{"lat":3.0,"lon":101.0},{"lat":3.0,"lon":101.01}]}]}"""
        val ways = SpeedLimit.parse(json)
        assertEquals(2, ways.size)
        assertEquals(90, SpeedLimit.at(ways, LatLon(3.00005, 101.005)))
        assertEquals(30, SpeedLimit.at(ways, LatLon(3.00028, 101.005)))
        assertNull(SpeedLimit.at(ways, LatLon(3.01, 101.005)))
        assertTrue(SpeedLimit.url(listOf(LatLon(3.0, 101.0))).startsWith("https://overpass-api.de/api/interpreter?data="))
    }

    @Test fun turnKinds() {
        assertNull(Turns.classify(10.0))
        assertNull(Turns.classify(-20.0))
        assertEquals(TurnKind.SLIGHT_RIGHT, Turns.classify(35.0))
        assertEquals(TurnKind.LEFT, Turns.classify(-90.0))
        assertEquals(TurnKind.SHARP_RIGHT, Turns.classify(140.0))
        assertEquals(TurnKind.U_TURN_LEFT, Turns.classify(-175.0))
        assertEquals("turn-slight_left", TurnKind.SLIGHT_LEFT.icon)
    }

    @Test fun turnsFromRouteGeometry() {
        // North for about 200 m, then east for about 200 m: a right turn at index 2.
        val shape = listOf(LatLon(3.000, 101.0), LatLon(3.001, 101.0), LatLon(3.002, 101.0), LatLon(3.002, 101.001), LatLon(3.002, 101.002))
        val route = Route(
            TravelMode.CAR, shape,
            listOf(Maneuver("Drive north.", 0), Maneuver("Turn right onto Jalan A.", 2), Maneuver("You have arrived at your destination.", 4)),
            400.0, 60.0,
        )
        val turns = Turns.of(route)
        assertEquals(1, turns.size)
        assertEquals(TurnKind.RIGHT, turns[0].kind)
        assertEquals(0.0, turns[0].incomingBearing, 1.0)
        assertEquals(route.cumulative[2], turns[0].atMeters, 0.001)
    }

    @Test fun offRouteTurnsBackBeforeRerouting() {
        val m = OffRouteMonitor(confirmFixes = 2, turnBackMs = 15_000, extraAwayMeters = 100.0)
        assertEquals(OffRouteAction.NONE, m.update(false, 5.0, 0))
        assertEquals(OffRouteAction.NONE, m.update(true, 70.0, 1_000)) // one blip is not enough
        assertEquals(OffRouteAction.TURN_BACK, m.update(true, 80.0, 3_000))
        assertEquals(OffRouteAction.NONE, m.update(true, 120.0, 6_000)) // still inside the grace
        assertEquals(OffRouteAction.REROUTE, m.update(true, 190.0, 9_000)) // clearly heading away
        // Coming back clears everything.
        assertEquals(OffRouteAction.NONE, m.update(false, 10.0, 10_000))
        assertEquals(OffRouteAction.NONE, m.update(true, 70.0, 11_000))
        assertEquals(OffRouteAction.TURN_BACK, m.update(true, 75.0, 12_000))
        // Waiting too long reroutes even without getting further away.
        assertEquals(OffRouteAction.REROUTE, m.update(true, 75.0, 27_500))
    }

    // ---- offline elevation and speed limit files ----

    private fun be(vararg parts: Any): ByteArray {
        val bytes = java.io.ByteArrayOutputStream()
        val out = java.io.DataOutputStream(bytes)
        parts.forEach {
            when (it) {
                is Int -> out.writeInt(it)
                is Short -> out.writeShort(it.toInt())
                is ByteArray -> out.write(it)
                is String -> out.write(it.toByteArray())
                else -> error("unsupported $it")
            }
        }
        return bytes.toByteArray()
    }

    private fun zlib(data: ByteArray): ByteArray {
        val deflater = java.util.zip.Deflater(9)
        deflater.setInput(data)
        deflater.finish()
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer))
        deflater.end()
        return out.toByteArray()
    }

    /** Writes an elevation file the way scripts/build_elevation.py does. [height] is (row from the north, column). */
    private fun demFile(samples: Int, tiles: Map<Pair<Int, Int>, (Int, Int) -> Int>): java.io.File {
        val blobs = tiles.map { (corner, height) ->
            val raw = java.io.ByteArrayOutputStream()
            val out = java.io.DataOutputStream(raw)
            for (row in 0 until samples) {
                var previous = 0
                for (col in 0 until samples) {
                    val v = height(row, col)
                    out.writeShort((v - previous).toShort().toInt()) // differences wrap like int16
                    previous = v
                }
            }
            corner to zlib(raw.toByteArray())
        }
        var offset = 6 + 4 + 4 + 12 * blobs.size
        val file = java.io.File.createTempFile("test", ".dem").apply { deleteOnExit() }
        val head = java.io.ByteArrayOutputStream()
        head.write(be("RRDEM1", blobs.size, samples))
        blobs.forEach { (corner, blob) ->
            head.write(be(corner.first.toShort(), corner.second.toShort(), offset, blob.size))
            offset += blob.size
        }
        file.writeBytes(head.toByteArray() + blobs.fold(ByteArray(0)) { a, b -> a + b.second })
        return file
    }

    @Test fun offlineElevationFile() {
        val void = -32768
        val file = demFile(
            101,
            mapOf((3 to 101) to { row: Int, col: Int -> if (row == 10 && col == 10) void else 100 + 2 * col + row }),
        )
        assertTrue(ElevationGrid.isElevationFile(file.readBytes()))
        val grid = ElevationGrid.open(file)!!
        // 101 samples span one degree: 100 steps. Latitude 3.5 is row 50, longitude 101.25 is column 25.
        assertEquals(100.0 + 2 * 25 + 50, grid.heightAt(3.5, 101.25)!!, 0.001)
        // Half way between columns 25 and 26: one more metre.
        assertEquals(100.0 + 2 * 25.5 + 50, grid.heightAt(3.5, 101.255)!!, 0.001)
        // Half way between rows 50 and 51 (rows run north to south).
        assertEquals(100.0 + 2 * 25 + 50.5, grid.heightAt(3.495, 101.25)!!, 0.001)
        // A hole falls back to the nearest sample that has data.
        assertEquals(100.0 + 2 * 11 + 10, grid.heightAt(3.0 + (1 - 10.2 / 100), 101.0 + 10.2 / 100)!!, 0.001)
        // A tile that is not in the file.
        assertNull(grid.heightAt(4.5, 101.5))

        val inside = (0 until 10).map { LatLon(3.5, 101.2 + it * 0.01) }
        assertEquals(10, grid.heights(inside)!!.size)
        // One point outside the file is filled from its neighbour; many are not worth trusting.
        val oneGap = inside + LatLon(9.0, 101.2)
        assertEquals(11, grid.heights(oneGap)!!.size)
        assertEquals(grid.heights(oneGap)!![9], grid.heights(oneGap)!![10], 0.001)
        assertNull(grid.heights(listOf(LatLon(9.0, 101.2), LatLon(9.1, 101.2))))
        assertNull(ElevationGrid.open(java.io.File.createTempFile("bad", ".dem").apply { writeText("nope"); deleteOnExit() }))
    }

    /** Writes a speed limit file like scripts/build_limits.py: cells of 2000 units (0.02 degrees). */
    private fun limitFile(cells: Map<Pair<Int, Int>, List<Pair<Int, List<Pair<Int, Int>>>>>): java.io.File {
        val blobs = cells.map { (cell, ways) ->
            val raw = java.io.ByteArrayOutputStream()
            raw.write(be(ways.size))
            ways.forEach { (kmh, points) ->
                raw.write(byteArrayOf(kmh.toByte()))
                raw.write(be(points.size.toShort()))
                raw.write(be(points[0].first, points[0].second))
                points.zipWithNext().forEach { (a, b) -> raw.write(be((b.first - a.first).toShort(), (b.second - a.second).toShort())) }
            }
            cell to zlib(raw.toByteArray())
        }
        var offset = 6 + 4 + 4 + 16 * blobs.size
        val head = java.io.ByteArrayOutputStream()
        head.write(be("RRLIM1", 2000, blobs.size))
        blobs.forEach { (cell, blob) ->
            head.write(be(cell.first, cell.second, offset, blob.size))
            offset += blob.size
        }
        val file = java.io.File.createTempFile("test", ".lim").apply { deleteOnExit() }
        file.writeBytes(head.toByteArray() + blobs.fold(ByteArray(0)) { a, b -> a + b.second })
        return file
    }

    @Test fun offlineSpeedLimitFile() {
        // Cell (150, 5050) covers latitude 3.00-3.02 and longitude 101.00-101.02.
        val road = 90 to listOf(300_100 to 10_100_500, 300_100 to 10_101_500) // east-west at 3.001, 101.005 to 101.015
        val crossing = 60 to listOf(300_100 to 10_101_900, 300_100 to 10_102_100) // runs into the next cell east
        val file = limitFile(
            mapOf(
                (150 to 5050) to listOf(road, crossing),
                (150 to 5051) to listOf(crossing),
            ),
        )
        assertTrue(LimitIndex.isLimitFile(file.readBytes()))
        val index = LimitIndex.open(file)!!
        val near = index.waysNear(listOf(LatLon(3.001, 101.010)))
        assertEquals(setOf(90, 60), near.map { it.kmh }.toSet()) // the crossing road is in a neighbouring cell too
        assertEquals(90, SpeedLimit.at(near, LatLon(3.0011, 101.010)))
        // The crossing road is stored in two cells but comes back once.
        assertEquals(1, index.waysNear(listOf(LatLon(3.001, 101.0195), LatLon(3.001, 101.0205))).count { it.kmh == 60 })
        assertTrue(index.waysNear(listOf(LatLon(5.0, 102.0))).isEmpty())
        assertNull(LimitIndex.open(java.io.File.createTempFile("bad", ".lim").apply { writeText("nope"); deleteOnExit() }))
    }

    @Test fun metWarningsAnnouncedOnce() {
        val flood = Warning("Flood warning", "Heavy rain in Selangor and Perak.", null, null)
        val heat = Warning("Heat warning", "Hot weather in Kedah.", null, null)
        val states = setOf("Selangor")
        val (first, remembered) = MetMalaysia.unannounced(listOf(flood, heat), states, emptySet())
        assertEquals(listOf(flood), first) // the heat warning is for another state
        val (again, kept) = MetMalaysia.unannounced(listOf(flood, heat), states, remembered)
        assertTrue(again.isEmpty())
        assertEquals(remembered, kept)
        // Once it ends it is forgotten, so the same warning coming back is announced again.
        val (none, forgotten) = MetMalaysia.unannounced(emptyList(), states, remembered)
        assertTrue(none.isEmpty() && forgotten.isEmpty())
        assertEquals(listOf(flood), MetMalaysia.unannounced(listOf(flood), states, forgotten).first)
    }
}
